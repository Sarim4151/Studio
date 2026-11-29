package com.sarim.studio.data

import java.net.URL

/** URL checks shared by remote image and video imports. Redirects are validated one hop at a time. */
internal object AssetRemoteUrlPolicy {
    const val MAX_REDIRECTS = 5

    fun validate(url: URL) {
        require(url.protocol.equals("https", ignoreCase = true)) { "Only HTTPS asset URLs are accepted" }
        val host = url.host.lowercase().trimEnd('.')
        require(host.isNotBlank() && host.contains('.')) { "Asset URL must use a public hostname" }
        require(url.userInfo == null) { "Asset URLs cannot contain embedded credentials" }
        require(url.port == -1 || url.port == 443) { "Asset URLs must use the standard HTTPS port" }
        require(host != "localhost" && !host.endsWith(".localhost") && !host.endsWith(".local")) {
            "Local network asset URLs are not accepted"
        }
        require(!host.matches(Regex("[0-9.]+")) && !host.contains(':')) {
            "IP-literal asset URLs are not accepted"
        }
    }

    fun resolveRedirect(current: URL, location: String?): URL {
        require(!location.isNullOrBlank()) { "Asset server returned a redirect without a destination" }
        val next = URL(current, location)
        validate(next)
        return next
    }
}
