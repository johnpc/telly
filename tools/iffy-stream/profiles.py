"""Fault-profile grammar for the iffy stream server.

A profile string is ``name[;key=value...]`` and profiles compose with ``+``:
``realtime;rate=0.9+wrong-type+unaligned``. The catalog is the table in
docs/stream-resilience.md; this module is the single parser every route uses.
Unknown names or keys raise ``ProfileError`` so a typo never tests the happy
path by accident.
"""

from __future__ import annotations

from dataclasses import dataclass, field

CATALOG: dict[str, dict[str, float | int | str]] = {
    "clean": {},
    "realtime": {"rate": 1.0, "preroll": 0.0},
    "slow-ramp": {"ramp": 1.0, "fraction": 0.1},
    "stall": {"at": 10.0, "for": 8.0},
    "drop": {"at": 10.0},
    "reset": {"at": 10.0},
    "dead": {},
    "eof": {},
    "slow-ttfb": {"ms": 5000},
    "fail-first": {"n": 1, "status": 503},
    "redirect": {"scheme": "http", "hops": 1},
    "wrong-type": {"type": "video/mp4"},
    "unaligned": {"offset": 4},
    "starve": {"rate": 0.7},
    "hls-404": {"seq": 2},
    "hls-stale": {"at": 10.0, "for": 15.0},
}

PACED = {"realtime", "slow-ramp", "stall", "drop", "reset", "slow-ttfb", "starve"}
PACING_OWNERS = {"realtime", "starve"}


class ProfileError(ValueError):
    """Malformed or unknown profile text."""


@dataclass
class Profile:
    """Parsed, composed fault profile. ``opts[name][key]`` holds every value."""

    names: list[str]
    opts: dict[str, dict[str, float | int | str]] = field(default_factory=dict)

    def has(self, name: str) -> bool:
        return name in self.opts

    def get(self, name: str, key: str) -> float | int | str:
        return self.opts[name][key]

    def num(self, name: str, key: str) -> float:
        return float(self.opts[name][key])

    @property
    def paced(self) -> bool:
        return any(n in PACED for n in self.names)

    @property
    def rate(self) -> float:
        for owner in PACING_OWNERS:
            if owner in self.opts:
                return self.num(owner, "rate")
        return 1.0

    @property
    def preroll_s(self) -> float:
        return self.num("realtime", "preroll") if self.has("realtime") else 0.0

    def without(self, name: str) -> str:
        """The profile text minus one member (used to build redirect targets)."""
        return "+".join(render(n, self.opts[n]) for n in self.names if n != name) or "clean"

    def text(self) -> str:
        return "+".join(render(n, self.opts[n]) for n in self.names)


def render(name: str, opts: dict[str, float | int | str]) -> str:
    extras = ";".join(f"{k}={v}" for k, v in opts.items() if CATALOG[name].get(k) != v)
    return f"{name};{extras}" if extras else name


def parse(text: str) -> Profile:
    names: list[str] = []
    opts: dict[str, dict[str, float | int | str]] = {}
    for member in text.split("+"):
        name, *pairs = member.split(";")
        if name not in CATALOG:
            raise ProfileError(f"unknown profile {name!r}")
        if name in opts:
            raise ProfileError(f"profile {name!r} given twice")
        values = dict(CATALOG[name])
        for pair in pairs:
            key, _, raw = pair.partition("=")
            if key not in values:
                raise ProfileError(f"unknown key {key!r} for profile {name!r}")
            values[key] = _coerce(values[key], raw)
        names.append(name)
        opts[name] = values
    if len(PACING_OWNERS & set(names)) > 1:
        raise ProfileError("realtime and starve both own pacing; pick one")
    return Profile(names, opts)


def _coerce(default: float | int | str, raw: str) -> float | int | str:
    if isinstance(default, bool):
        return raw == "true"
    if isinstance(default, int):
        return int(raw)
    if isinstance(default, float):
        return float(raw)
    return raw
