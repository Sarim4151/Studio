package com.sarim.studio.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class Phase3AssetProvidersTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun metHandlesJsonNullEmptyMissingFieldsAndValidArtwork(): Unit = runBlocking {
        val provider = MetropolitanMuseumProvider(
            jsonFetcher = { url ->
                when {
                    url.contains("q=nulltest") -> json.parseToJsonElement("""{"total":0,"objectIDs":null}""")
                    url.contains("q=empty") -> json.parseToJsonElement("""{"total":0}""")
                    url.contains("q=valid") -> json.parseToJsonElement("""{"total":2,"objectIDs":[101,102]}""")
                    url.endsWith("/101") -> json.parseToJsonElement(
                        """{"objectID":101,"isPublicDomain":true,"title":"Starry Map","primaryImage":"https://images.metmuseum.org/full.jpg","primaryImageSmall":"https://images.metmuseum.org/small.jpg","artistDisplayName":"Jane Doe","objectURL":"https://www.metmuseum.org/art/collection/search/101"}""",
                    )
                    url.endsWith("/102") -> json.parseToJsonElement(
                        """{"objectID":102,"isPublicDomain":false,"title":"Restricted","primaryImage":"https://images.metmuseum.org/r.jpg"}""",
                    )
                    else -> json.parseToJsonElement("""{}""")
                }
            },
        )
        assertTrue(provider.search("nulltest").isEmpty())
        assertTrue(provider.search("empty").isEmpty())
        val valid = provider.search("valid")
        assertEquals(1, valid.size)
        assertEquals("Starry Map", valid.single().title)
        assertEquals("https://images.metmuseum.org/small.jpg", valid.single().downloadUrl)
        assertEquals("CC0-1.0", valid.single().licenseId)
        assertEquals("Jane Doe", valid.single().creator)
    }

    @Test
    fun artInstituteSendsDocumentedHeaderParsesValidAndHandlesHttp403Gracefully(): Unit = runBlocking {
        var capturedHeaders = emptyMap<String, String>()
        val okProvider = ArtInstituteProvider(
            jsonFetcher = { _, headers ->
                capturedHeaders = headers
                json.parseToJsonElement(
                    """
                    {
                      "config": {"iiif_url": "https://www.artic.edu/iiif/2"},
                      "data": [
                        {"id": 10, "title": "Ocean Study", "image_id": "abc-123", "artist_title": "Artist A", "is_public_domain": true, "thumbnail": {"width": 1600, "height": 900, "alt_text": "Waves"}},
                        {"id": 11, "title": "No Image", "image_id": null, "is_public_domain": true}
                      ]
                    }
                    """.trimIndent(),
                )
            },
        )
        val results = okProvider.search("ocean")
        assertTrue(capturedHeaders["AIC-User-Agent"].orEmpty().contains("StudioAndroid"))
        assertEquals(1, results.size)
        assertEquals("Ocean Study", results.single().title)
        assertEquals(1600, results.single().width)
        assertEquals("https://www.artic.edu/iiif/2/abc-123/full/1686,/0/default.jpg", results.single().downloadUrl)

        val forbiddenProvider = ArtInstituteProvider(
            jsonFetcher = { _, _ -> throw AssetHttpException(403, null, "Asset provider returned HTTP 403") },
        )
        val error = assertThrows(AssetHttpException::class.java) {
            runBlocking { forbiddenProvider.search("ocean") }
        }
        assertEquals(403, error.httpStatus)
        assertFalse(error.isRetryable)
    }

    @Test
    fun wikimediaRequestsMimeSizeFiltersSvgAndPdfAndPrefersRasterThumbnail(): Unit = runBlocking {
        val provider = WikimediaCommonsProvider(
            jsonFetcher = {
                json.parseToJsonElement(
                    """
                    {
                      "query": {
                        "pages": [
                          {
                            "title": "File:Ocean_current_map.jpg",
                            "imageinfo": [{
                              "url": "https://upload.wikimedia.org/wikipedia/commons/full.jpg",
                              "thumburl": "https://upload.wikimedia.org/wikipedia/commons/thumb/1600px-full.jpg",
                              "mime": "image/jpeg",
                              "thumbwidth": 1600,
                              "thumbheight": 900,
                              "size": 524288,
                              "extmetadata": {
                                "Artist": {"value": "NASA"},
                                "LicenseShortName": {"value": "CC BY-SA 4.0"},
                                "LicenseUrl": {"value": "https://creativecommons.org/licenses/by-sa/4.0/"}
                              }
                            }]
                          },
                          {
                            "title": "File:Diagram.svg",
                            "imageinfo": [{
                              "url": "https://upload.wikimedia.org/wikipedia/commons/Diagram.svg",
                              "mime": "image/svg+xml"
                            }]
                          },
                          {
                            "title": "File:Paper.pdf",
                            "imageinfo": [{
                              "url": "https://upload.wikimedia.org/wikipedia/commons/Paper.pdf",
                              "mime": "application/pdf"
                            }]
                          }
                        ]
                      }
                    }
                    """.trimIndent(),
                )
            },
        )
        val url = provider.buildSearchUrl("ocean", 5)
        assertTrue(url.contains("iiprop=url%7Cmime%7Csize%7Cextmetadata"))
        assertTrue(url.contains("iiurlwidth=1600"))

        val results = provider.search("ocean", 5)
        assertEquals(1, results.size)
        val item = results.single()
        assertEquals("image/jpeg", item.mimeType)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/thumb/1600px-full.jpg", item.downloadUrl)
        assertEquals(1600, item.width)
        assertEquals("CC BY-SA 4.0", item.licenseId)
        assertFalse(RasterImageFilter.isSupportedRasterImage("image/svg+xml", "https://example.org/a.svg"))
        assertFalse(RasterImageFilter.isSupportedRasterImage("application/pdf", "https://example.org/a.pdf"))
        assertFalse(RasterImageFilter.isSupportedRasterImage("image/jpeg", "https://example.org/fake.svg"))
    }

    @Test
    fun assetHttpClientRespectsRetryAfterBoundsRetriesAndStopsOnPermanentHttp(): Unit = runBlocking {
        assertEquals(2_000L, AssetHttpClient.parseRetryAfterMs("2"))

        var calls = 0
        val delays = mutableListOf<Long>()
        val value = AssetHttpClient.executeWithBackoff(
            policy = BoundedAssetRetryPolicy(maxAttempts = 3, initialDelayMs = 100L, maxDelayMs = 500L),
            delayFn = { delays += it },
            jitterFn = { 0.0 },
        ) {
            calls++
            if (calls == 1) throw AssetHttpException(429, retryAfterMs = 1_500L, message = "HTTP 429")
            if (calls == 2) throw IOException("transient socket error")
            "ok"
        }
        assertEquals("ok", value)
        assertEquals(3, calls)
        assertEquals(listOf(1_500L, 200L), delays)

        // Permanent 403 must stop after 1 attempt
        var permanentCalls = 0
        assertThrows(AssetHttpException::class.java) {
            runBlocking {
                AssetHttpClient.executeWithBackoff(
                    policy = BoundedAssetRetryPolicy(maxAttempts = 3, initialDelayMs = 50L),
                    delayFn = {},
                ) {
                    permanentCalls++
                    throw AssetHttpException(403, null, "Forbidden")
                }
            }
        }
        assertEquals(1, permanentCalls)
    }

    @Test
    fun pixabayParsesImagesVideosThumbnailsRenditionsAndEnforces24hCache(): Unit = runBlocking {
        var now = 1_000_000L
        val cache = AssetSearchCache(cacheFile = null, clockMs = { now })
        var networkCalls = 0
        val provider = PixabayProvider(
            apiKey = { "test-pixabay-key" },
            cache = cache,
            jsonFetcher = { url ->
                networkCalls++
                if (url.contains("/api/videos/")) {
                    json.parseToJsonElement(
                        """
                        {
                          "hits": [{
                            "id": 77,
                            "tags": "ocean, currents, earth",
                            "duration": 18,
                            "user": "OceanFilmer",
                            "pageURL": "https://pixabay.com/videos/id-77/",
                            "videos": {
                              "large": {"url": "https://cdn.pixabay.com/large.mp4", "width": 3840, "height": 2160, "size": 90000000, "thumbnail": "https://cdn.pixabay.com/thumb-l.jpg"},
                              "medium": {"url": "https://cdn.pixabay.com/med.mp4", "width": 1280, "height": 720, "size": 12000000, "thumbnail": "https://cdn.pixabay.com/thumb-m.jpg"},
                              "small": {"url": "https://cdn.pixabay.com/small.mp4", "width": 640, "height": 360, "size": 4000000, "thumbnail": "https://cdn.pixabay.com/thumb-s.jpg"}
                            }
                          }]
                        }
                        """.trimIndent(),
                    )
                } else {
                    json.parseToJsonElement(
                        """
                        {
                          "hits": [{
                            "id": 88,
                            "tags": "ocean, waves",
                            "user": "WaveShot",
                            "pageURL": "https://pixabay.com/photos/id-88/",
                            "previewURL": "https://cdn.pixabay.com/prev.jpg",
                            "largeImageURL": "https://cdn.pixabay.com/large.jpg",
                            "imageWidth": 1920,
                            "imageHeight": 1080,
                            "imageSize": 450000
                          }]
                        }
                        """.trimIndent(),
                    )
                }
            },
        )

        val videos = provider.search("ocean", 5, AssetMediaFilter.VIDEO)
        assertEquals(1, videos.size)
        val vid = videos.single()
        assertEquals("Video", vid.assetType)
        assertEquals("https://cdn.pixabay.com/med.mp4", vid.downloadUrl) // skipped 4K/90MB large, chose 720p medium
        assertEquals("https://cdn.pixabay.com/thumb-m.jpg", vid.previewUrl)
        assertEquals(1280, vid.width)
        assertEquals(720, vid.height)
        assertEquals(18_000L, vid.durationMs)
        assertEquals(1, networkCalls)

        // Within 24 hours -> served from cache without network call
        now += 12L * 60L * 60L * 1000L
        val cached = provider.search("ocean", 5, AssetMediaFilter.VIDEO)
        assertEquals(1, cached.size)
        assertEquals(1, networkCalls)

        // Past 24 hours -> cache expires and refreshes
        now += 13L * 60L * 60L * 1000L
        provider.search("ocean", 5, AssetMediaFilter.VIDEO)
        assertEquals(2, networkCalls)

        // Missing API key rejected
        val unconfigured = PixabayProvider(apiKey = { null })
        assertFalse(unconfigured.isConfigured)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { unconfigured.search("ocean") }
        }
    }

    @Test
    fun openverseNasaAndClevelandParseMetadataFilterUnsupportedAndPreserveLicences(): Unit = runBlocking {
        val openverse = OpenverseImagesProvider(
            jsonFetcher = {
                json.parseToJsonElement(
                    """
                    {
                      "results": [
                        {"id":"ov1","title":"Nebula","url":"https://images.example.org/nebula.jpg","thumbnail":"https://images.example.org/thumb.jpg","foreign_landing_url":"https://openverse.org/image/ov1","filetype":"jpg","creator":"Astro","license":"by","license_version":"4.0","width":1920,"height":1080},
                        {"id":"ov2","title":"Vector","url":"https://images.example.org/icon.svg","filetype":"svg","license":"cc0"}
                      ]
                    }
                    """.trimIndent(),
                )
            },
        )
        val ovResults = openverse.search("nebula")
        assertEquals(1, ovResults.size)
        assertEquals("BY-4.0", ovResults.single().licenseId)

        val nasa = NasaImagesProvider(
            jsonFetcher = {
                json.parseToJsonElement(
                    """
                    {
                      "collection": {
                        "items": [{
                          "data": [{"nasa_id":"PIA12345","title":"Europa Surface","center":"JPL","description":"Icy crust","keywords":["Europa","Jupiter"]}],
                          "links": [{"href":"https://images-assets.nasa.gov/image/PIA12345/PIA12345~thumb.jpg"}]
                        }]
                      }
                    }
                    """.trimIndent(),
                )
            },
        )
        val nasaResults = nasa.search("europa")
        assertEquals(1, nasaResults.size)
        assertEquals("NASA / JPL", nasaResults.single().attribution)
        assertEquals("NASA-MEDIA-TERMS-REVIEW", nasaResults.single().licenseId)

        val cleveland = ClevelandMuseumProvider(
            jsonFetcher = {
                json.parseToJsonElement(
                    """
                    {
                      "data": [{
                        "id": 500,
                        "title": "Celestial Globe",
                        "url": "https://www.clevelandart.org/art/500",
                        "creators": [{"description": "Maker X"}],
                        "images": {
                          "web": {"url": "https://openaccess-cdn.clevelandart.org/500_web.jpg", "width": "900", "height": "600"},
                          "print": {"url": "https://openaccess-cdn.clevelandart.org/500_print.jpg", "width": "1800", "height": "1200"},
                          "full": {"url": "https://openaccess-cdn.clevelandart.org/500_full.tif", "width": "8000", "height": "6000"}
                        }
                      }]
                    }
                    """.trimIndent(),
                )
            },
        )
        val cmaResults = cleveland.search("globe")
        assertEquals(1, cmaResults.size)
        assertEquals("https://openaccess-cdn.clevelandart.org/500_print.jpg", cmaResults.single().downloadUrl)
        assertEquals("CC0-1.0", cmaResults.single().licenseId)
        assertEquals(1800, cmaResults.single().width)
    }

    @Test
    fun assetHttpClientRedactsApiKeysAndTokensFromUrlsAndErrorMessages() {
        val raw = "Failed GET https://pixabay.com/api/?key=PIXABAY_SECRET_123&q=ocean&token=FS_TOK_999&api_key=GM_KEY_777"
        val redacted = AssetHttpClient.redactQuerySecrets(raw)
        assertFalse(redacted.contains("PIXABAY_SECRET_123"))
        assertFalse(redacted.contains("FS_TOK_999"))
        assertFalse(redacted.contains("GM_KEY_777"))
        assertTrue(redacted.contains("q=ocean"))
        assertTrue(redacted.contains("key=[REDACTED]"))
        assertTrue(redacted.contains("token=[REDACTED]"))
        assertTrue(redacted.contains("api_key=[REDACTED]"))
    }

    @Test
    fun providersBuildPaginatedSearchUrlsForPageTwo() {
        val wikiUrl = WikimediaCommonsProvider().buildSearchUrl("ocean", 10, page = 2)
        assertTrue(wikiUrl.contains("gsroffset=10"))

        val openverseUrl = OpenverseImagesProvider().buildSearchUrl("ocean", 10, page = 2)
        assertTrue(openverseUrl.contains("page=2"))

        val articUrl = ArtInstituteProvider().buildSearchUrl("ocean", 10, page = 2)
        assertTrue(articUrl.contains("page=2"))

        val pixabayImgUrl = PixabayProvider(apiKey = { "k" }).buildImageSearchUrl("k", "ocean", 10, page = 2)
        assertTrue(pixabayImgUrl.contains("page=2"))

        val pixabayVidUrl = PixabayProvider(apiKey = { "k" }).buildVideoSearchUrl("k", "ocean", 10, page = 2)
        assertTrue(pixabayVidUrl.contains("page=2"))
    }

    @Test
    fun keylessFreeVideoProvidersResolveMp4ClipsFromInternetArchiveNasaAndWikimedia(): Unit = runBlocking {
        // 1. Internet Archive Video (zero API key)
        val ia = InternetArchiveVideoProvider(
            jsonFetcher = { url ->
                if (url.contains("advancedsearch.php")) {
                    json.parseToJsonElement(
                        """
                        {
                          "response": {
                            "docs": [{
                              "identifier": "ocean_waves_cc0",
                              "title": "Ocean Waves Footage",
                              "creator": "Public Film Archive",
                              "licenseurl": "https://creativecommons.org/publicdomain/zero/1.0/",
                              "description": "Calm ocean waves at sunset"
                            }]
                          }
                        }
                        """.trimIndent(),
                    )
                } else {
                    json.parseToJsonElement(
                        """
                        {
                          "result": [
                            {"name": "ocean_waves_512kb.mp4", "size": "2000000", "width": "480", "height": "360", "length": "14.5"},
                            {"name": "ocean_waves_hd.mp4", "size": "12000000", "width": "1280", "height": "720", "length": "00:00:14.5"}
                          ]
                        }
                        """.trimIndent(),
                    )
                }
            },
        )
        assertFalse(ia.requiresApiKey)
        assertTrue(ia.isConfigured)
        assertTrue(ia.buildSearchUrl("ocean", 6, page = 2).contains("page=2"))
        val iaResults = ia.search("ocean", 4, AssetMediaFilter.VIDEO)
        assertEquals(1, iaResults.size)
        assertEquals("Video", iaResults.single().assetType)
        assertEquals("video/mp4", iaResults.single().mimeType)
        assertEquals("CC0-1.0", iaResults.single().licenseId)
        assertTrue(iaResults.single().downloadUrl.endsWith("/ocean_waves_hd.mp4"))
        assertEquals(1280, iaResults.single().width)
        assertEquals(14_500L, iaResults.single().durationMs)

        // 2. NASA Image and Video Library (zero API key, video mode)
        val nasa = NasaImagesProvider(
            jsonFetcher = { url ->
                if (url.contains("media_type=video")) {
                    json.parseToJsonElement(
                        """
                        {
                          "collection": {
                            "items": [{
                              "href": "http://images-assets.nasa.gov/video/NHQ_2025/collection.json",
                              "data": [{"nasa_id": "NHQ_2025", "title": "Earth Orbit Timelapse", "center": "HQ"}],
                              "links": [{"href": "https://images-assets.nasa.gov/video/NHQ_2025/NHQ_2025~thumb.jpg", "render": "image"}]
                            }]
                          }
                        }
                        """.trimIndent(),
                    )
                } else {
                    json.parseToJsonElement(
                        """
                        [
                          "http://images-assets.nasa.gov/video/NHQ_2025/NHQ_2025~orig.mp4",
                          "http://images-assets.nasa.gov/video/NHQ_2025/NHQ_2025~medium.mp4",
                          "https://images-assets.nasa.gov/video/NHQ_2025/NHQ_2025~thumb.jpg"
                        ]
                        """.trimIndent(),
                    )
                }
            },
        )
        val nasaVideos = nasa.search("earth", 4, AssetMediaFilter.VIDEO)
        assertEquals(1, nasaVideos.size)
        assertEquals("Video", nasaVideos.single().assetType)
        assertEquals("https://images-assets.nasa.gov/video/NHQ_2025/NHQ_2025~medium.mp4", nasaVideos.single().downloadUrl)

        // 3. Wikimedia Commons (zero API key, video mode)
        val wiki = WikimediaCommonsProvider(
            jsonFetcher = {
                json.parseToJsonElement(
                    """
                    {
                      "query": {
                        "pages": [{
                          "title": "File:Solar_flare_clip.mp4",
                          "imageinfo": [{
                            "url": "https://upload.wikimedia.org/wikipedia/commons/Solar_flare_clip.mp4",
                            "thumburl": "https://upload.wikimedia.org/wikipedia/commons/thumb/Solar_flare_clip.jpg",
                            "mime": "video/mp4",
                            "width": 1280,
                            "height": 720,
                            "size": 8000000,
                            "duration": 9.5,
                            "extmetadata": {
                              "Artist": {"value": "NASA SDO"},
                              "LicenseShortName": {"value": "CC0-1.0"}
                            }
                          }]
                        }]
                      }
                    }
                    """.trimIndent(),
                )
            },
        )
        val wikiVideos = wiki.search("solar flare", 4, AssetMediaFilter.VIDEO)
        assertEquals(1, wikiVideos.size)
        assertEquals("Video", wikiVideos.single().assetType)
        assertEquals("video/mp4", wikiVideos.single().mimeType)
        assertEquals(9_500L, wikiVideos.single().durationMs)

        // 4. Catalog exposes keyless Internet Archive Video by default
        assertTrue(AssetProviderCatalog.providers.any { it.providerName == "Internet Archive Video" && !it.requiresApiKey && it.isConfigured })
    }

    @Test
    fun keylessAudioAndINaturalistProvidersParseMetadataAndRegisterInCatalog(): Unit = runBlocking {
        val ovAudio = OpenverseAudioProvider(
            jsonFetcher = {
                json.parseToJsonElement(
                    """
                    {
                      "results": [{
                        "id": "aud-1",
                        "title": "Ambient Space Pad",
                        "url": "https://audio.example.org/space.mp3",
                        "foreign_landing_url": "https://openverse.org/audio/aud-1",
                        "filetype": "mp3",
                        "creator": "SynthLab",
                        "license": "cc0",
                        "license_version": "1.0",
                        "duration": 42000
                      }]
                    }
                    """.trimIndent(),
                )
            },
        )
        val ovRes = ovAudio.search("ambient", 4, AssetMediaFilter.AUDIO)
        assertEquals(1, ovRes.size)
        assertEquals("Audio", ovRes.single().assetType)
        assertEquals("audio/mpeg", ovRes.single().mimeType)
        assertEquals("CC0-1.0", ovRes.single().licenseId)
        assertEquals(42_000L, ovRes.single().durationMs)

        val iaAudio = InternetArchiveAudioProvider(
            jsonFetcher = { url ->
                if (url.contains("advancedsearch.php")) {
                    json.parseToJsonElement(
                        """
                        {
                          "response": {
                            "docs": [{
                              "identifier": "rain_soundscape",
                              "title": "Rain Soundscape",
                              "creator": "NatureRec",
                              "licenseurl": "https://creativecommons.org/publicdomain/zero/1.0/"
                            }]
                          }
                        }
                        """.trimIndent(),
                    )
                } else {
                    json.parseToJsonElement(
                        """
                        {"result": [{"name": "rain.mp3", "size": "1500000", "length": "30.0"}]}
                        """.trimIndent(),
                    )
                }
            },
        )
        val iaRes = iaAudio.search("rain", 4, AssetMediaFilter.AUDIO)
        assertEquals(1, iaRes.size)
        assertEquals("Audio", iaRes.single().assetType)
        assertEquals("CC0-1.0", iaRes.single().licenseId)
        assertEquals(30_000L, iaRes.single().durationMs)

        val inat = INaturalistProvider(
            jsonFetcher = {
                json.parseToJsonElement(
                    """
                    {
                      "results": [{
                        "id": 9001,
                        "taxon": {"preferred_common_name": "Monarch Butterfly"},
                        "user": {"login": "fieldbio"},
                        "photos": [{
                          "url": "https://inaturalist-open-data.s3.amazonaws.com/photos/1/square.jpg",
                          "license_code": "cc-by",
                          "original_dimensions": {"width": 1600, "height": 1200}
                        }]
                      }]
                    }
                    """.trimIndent(),
                )
            },
        )
        val inatRes = inat.search("butterfly", 4, AssetMediaFilter.IMAGE)
        assertEquals(1, inatRes.size)
        assertEquals("Monarch Butterfly", inatRes.single().title)
        assertEquals("CC-BY-4.0", inatRes.single().licenseId)
        assertTrue(inatRes.single().downloadUrl.contains("/large.jpg"))

        val names = AssetProviderCatalog.providers.map { it.providerName }.toSet()
        assertTrue("Openverse Audio" in names)
        assertTrue("Internet Archive Audio" in names)
        assertTrue("iNaturalist Open Photos" in names)
    }
}
