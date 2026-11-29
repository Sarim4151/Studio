package com.sarim.studio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.URL

class AssetRemoteUrlPolicyTest {
    @Test fun acceptsHttpsPublicHostsAndRelativeRedirects() {
        val start = URL("https://images.example.org/assets/a.jpg")
        AssetRemoteUrlPolicy.validate(start)
        assertEquals(
            URL("https://images.example.org/assets/b.jpg"),
            AssetRemoteUrlPolicy.resolveRedirect(start, "b.jpg")
        )
    }

    @Test fun acceptsHttpsCdnRedirectToAnotherPublicHost() {
        val start = URL("https://provider.example.org/image/1")
        assertEquals(
            URL("https://cdn.example.net/image/1"),
            AssetRemoteUrlPolicy.resolveRedirect(start, "https://cdn.example.net/image/1")
        )
    }

    @Test fun rejectsDowngradeAndLocalOrCredentialedTargets() {
        val start = URL("https://provider.example.org/image/1")
        listOf(
            "http://cdn.example.net/image.jpg",
            "https://localhost/image.jpg",
            "https://printer.local/image.jpg",
            "https://user:pass@cdn.example.net/image.jpg",
            "https://127.0.0.1/image.jpg",
            "https://cdn.example.net:8443/image.jpg"
        ).forEach { target ->
            assertThrows(IllegalArgumentException::class.java) {
                AssetRemoteUrlPolicy.resolveRedirect(start, target)
            }
        }
    }

    @Test fun rejectsUnsafeInitialUrls() {
        listOf("http://images.example.org/a.jpg", "https://localhost/a.jpg", "https://192.168.1.1/a.jpg")
            .forEach { value ->
                assertThrows(IllegalArgumentException::class.java) {
                    AssetRemoteUrlPolicy.validate(URL(value))
                }
            }
    }
}
