package com.johncorser.telly.features.settings

/**
 * Which option a freshly opened single-choice picker focuses: the current
 * value when it is one of the options (TiviMate lands on the checked row),
 * else the first option; null only for an empty list. A picker that opened
 * with NO focused row let the next D-pad press fall through to whatever lay
 * under the sheet (issue #13: the main menu on a MIBOX4).
 */
internal fun List<PickerOption>.initialFocusRaw(current: String): String? =
    (firstOrNull { it.raw == current } ?: firstOrNull())?.raw
