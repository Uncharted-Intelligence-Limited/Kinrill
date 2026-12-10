package com.uncharted.kinrill.domain

import com.uncharted.kinrill.BuildConfig
import java.net.URI

internal object KinrillAppLinks {
    private const val Path = "/link/"
    private val kinds = FamilyLink.Kind.entries.map { it.segment }.toSet() + "approval"
    private val fields = Regex("[A-Za-z0-9%&=+_.~-]{1,1400}")

    fun forSharing(code: String, identityUrl: String = BuildConfig.IDENTITY_URL): String {
        val origin = URI(identityUrl)
        val host = origin.host.lowercase()
        if (host == "kinrill.local" || origin.port !in setOf(-1, 443)) return code
        val link = URI(code)
        require(isKinrillLinkScheme(link.scheme) && link.host in kinds)
        val query = requireNotNull(link.rawQuery)
        require(fields.matches(query))
        // Keep the payload in the fragment so HTTP requests and link previews never send it to the server.
        return "https://$host$Path${link.host}#$query"
    }

    fun toNative(link: URI, identityUrl: String): String {
        val origin = URI(identityUrl)
        val defaultPort = if (link.scheme.equals("https", ignoreCase = true)) 443 else 80
        val kind = link.rawPath.orEmpty().removePrefix(Path)
        val payload = link.rawFragment
        require(!origin.host.equals("kinrill.local", ignoreCase = true) && origin.port in setOf(-1, 443) &&
            link.host.equals(origin.host, ignoreCase = true) && link.port in setOf(-1, defaultPort) &&
            link.rawUserInfo == null && link.rawPath == "$Path$kind" && kind in kinds &&
            link.rawQuery == null && payload != null && fields.matches(payload)) {
            "Open a Kinrill invitation or payment link from the app’s website."
        }
        return "$KinrillLinkScheme://$kind?$payload"
    }
}
