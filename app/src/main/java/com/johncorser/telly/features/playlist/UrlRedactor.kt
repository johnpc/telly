package com.johncorser.telly.features.playlist

/**
 * Strips provider credentials out of a URL before it reaches a report,
 * clipboard or share sheet, keeping the shape (scheme, host, port, path
 * depth, parameter names) a maintainer needs: `user:pass@` userinfo,
 * credential-named query values, and the Xtream Codes path idiom
 * `/live|movie|series|timeshift/<user>/<pass>/…` and `/<user>/<pass>/<id>.ext`.
 */
object UrlRedactor {
    const val MASK = "REDACTED"

    private val secretParams =
        setOf("username", "user", "password", "pass", "pwd", "token", "key", "apikey", "api_key", "auth")
    private val xtreamPrefixes = setOf("live", "movie", "series", "timeshift")

    fun redact(url: String): String {
        val scheme = url.substringBefore("://", missingDelimiterValue = "")
        if (scheme.isEmpty()) return url
        val rest = url.substringAfter("://")
        val authority = rest.substringBefore('/').substringBefore('?')
        val afterAuthority = rest.removePrefix(authority)
        val path = afterAuthority.substringBefore('?')
        val query = afterAuthority.substringAfter('?', missingDelimiterValue = "")
        val host = if ('@' in authority) "$MASK@" + authority.substringAfterLast('@') else authority
        val redactedQuery = if ('?' in afterAuthority) "?" + redactQuery(query) else ""
        return "$scheme://$host${redactPath(path)}$redactedQuery"
    }

    private fun redactQuery(query: String): String =
        query.split('&').joinToString("&") { pair ->
            val name = pair.substringBefore('=')
            if (name.lowercase() in secretParams && '=' in pair) "$name=$MASK" else pair
        }

    /** Xtream paths: the two segments after a known prefix, or the two before a numeric `id.ext` leaf. */
    private fun redactPath(path: String): String {
        val segments = path.split('/')
        val credsAt = credentialsAt(segments) ?: return path
        return segments
            .mapIndexed { index, segment -> if (index == credsAt || index == credsAt + 1) MASK else segment }
            .joinToString("/")
    }

    /** The index of the username segment, or null when the path carries no credentials. */
    private fun credentialsAt(segments: List<String>): Int? {
        val prefixAt = segments.indexOfFirst { it.lowercase() in xtreamPrefixes }
        val bareCredsAt = segments.size - CREDENTIAL_SEGMENTS - 1
        return when {
            prefixAt >= 0 && segments.size > prefixAt + CREDENTIAL_SEGMENTS -> prefixAt + 1
            bareCredsAt > 0 && looksLikeStreamLeaf(segments.last()) -> bareCredsAt
            else -> null
        }
    }

    private fun looksLikeStreamLeaf(leaf: String): Boolean = leaf.substringBefore('.').all(Char::isDigit) && '.' in leaf

    /** A credential pair is two segments (`/<user>/<pass>/`). */
    private const val CREDENTIAL_SEGMENTS = 2
}
