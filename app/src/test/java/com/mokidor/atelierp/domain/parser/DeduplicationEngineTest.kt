package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.model.ComfyRemoteWorkflowInfo
import com.mokidor.atelierp.domain.model.DuplicateMatchReason
import com.mokidor.atelierp.domain.model.PromptEntry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DeduplicationEngineTest {

    @Test
    fun `extractCanonicalSourceKey is domain-agnostic across mirrors, NSFW domains, query params, and API paths`() {
        val mirrorA = DeduplicationEngine.extractCanonicalSourceKey("https://mirror-a.example/images/42")
        val nsfwMirror = DeduplicationEngine.extractCanonicalSourceKey("https://nsfw-mirror.example/images/42?foo=1&utm_source=test#gallery")
        val apiEndpoint = DeduplicationEngine.extractCanonicalSourceKey("https://alt-host.example:8443/api/v1/images/42/")

        assertEquals("images:42", mirrorA)
        assertEquals(mirrorA, nsfwMirror)
        assertEquals(mirrorA, apiEndpoint)

        assertEquals("models:1024", DeduplicationEngine.extractCanonicalSourceKey("https://mirror-a.example/models/1024/my-lora-slug?modelVersionId=99"))
        assertEquals("models:1024", DeduplicationEngine.extractCanonicalSourceKey("https://nsfw.example/api/v1/models/1024"))
        assertEquals("posts:7788", DeduplicationEngine.extractCanonicalSourceKey("https://site.example/posts/7788/"))
        assertEquals("model-versions:5566", DeduplicationEngine.extractCanonicalSourceKey("https://site.example/api/v1/model-versions/5566"))

        // Non-item or reserved endpoints return null
        assertNull(DeduplicationEngine.extractCanonicalSourceKey("https://site.example/api/v1/model-versions/by-hash/ABCDEF1234"))
        assertNull(DeduplicationEngine.extractCanonicalSourceKey("https://site.example/images"))
        assertNull(DeduplicationEngine.extractCanonicalSourceKey("https://site.example/about"))
        assertNull(DeduplicationEngine.extractCanonicalSourceKey(""))
        assertNull(DeduplicationEngine.extractCanonicalSourceKey(null))
    }

    @Test
    fun `normalizeSourceUrl lowercases host, strips default ports, trailing slash, utm params, and fragments`() {
        assertEquals(
            "https://mirror-a.example/images/42?foo=1&bar=2",
            DeduplicationEngine.normalizeSourceUrl(
                "HTTPS://Mirror-A.Example:443/images/42/?utm_source=feed&foo=1&utm_medium=share&bar=2#top",
            ),
        )
        assertEquals(
            "http://local-node.example/models/7",
            DeduplicationEngine.normalizeSourceUrl("http://LOCAL-NODE.example:80/models/7/?utm_campaign=abc"),
        )
        assertEquals(
            "https://custom-port.example:8443/posts/9",
            DeduplicationEngine.normalizeSourceUrl("https://custom-port.example:8443/posts/9/"),
        )
        assertEquals("", DeduplicationEngine.normalizeSourceUrl("   "))
        assertEquals("", DeduplicationEngine.normalizeSourceUrl(null))
    }

    @Test
    fun `computeWorkflowFingerprint is SHA-256 invariant under key reordering and UI extra ds pan-zoom edits`() {
        val apiOrderA = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "z_turbo.safetensors", "weight_dtype": "default" } },
              "2": { "class_type": "KSampler", "inputs": { "seed": 123, "steps": 8, "cfg": 1.0 } }
            }
        """.trimIndent()
        val apiOrderB = """
            {
              "2": { "inputs": { "cfg": 1.0, "steps": 8, "seed": 123 }, "class_type": "KSampler" },
              "1": { "inputs": { "weight_dtype": "default", "unet_name": "z_turbo.safetensors" }, "class_type": "UNETLoader" }
            }
        """.trimIndent()
        val apiEdited = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "z_turbo.safetensors", "weight_dtype": "default" } },
              "2": { "class_type": "KSampler", "inputs": { "seed": 123, "steps": 12, "cfg": 1.0 } }
            }
        """.trimIndent()

        val fpA = DeduplicationEngine.computeWorkflowFingerprint(apiOrderA, null)
        val fpB = DeduplicationEngine.computeWorkflowFingerprint(apiOrderB, null)
        val fpEdited = DeduplicationEngine.computeWorkflowFingerprint(apiEdited, null)

        assertNotNull(fpA)
        assertEquals(64, fpA!!.length)
        assertTrue(fpA.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(fpA, fpB)
        assertNotEquals(fpA, fpEdited)

        // UI workflow viewport pan/zoom (`extra.ds`) must be stripped; empty `extra` removed
        val uiViewport1 = """
            {
              "nodes": [
                { "id": 1, "type": "CLIPTextEncode", "widgets_values": ["misty garden"] }
              ],
              "links": [],
              "extra": {
                "ds": { "scale": 1.0, "offset": [0, 0] }
              }
            }
        """.trimIndent()
        val uiViewport2 = """
            {
              "extra": {
                "ds": { "offset": [-420.5, 310.25], "scale": 0.65 }
              },
              "links": [],
              "nodes": [
                { "widgets_values": ["misty garden"], "type": "CLIPTextEncode", "id": 1 }
              ]
            }
        """.trimIndent()
        val uiNoExtra = """
            {
              "nodes": [
                { "id": 1, "type": "CLIPTextEncode", "widgets_values": ["misty garden"] }
              ],
              "links": []
            }
        """.trimIndent()
        val uiPromptChanged = """
            {
              "nodes": [
                { "id": 1, "type": "CLIPTextEncode", "widgets_values": ["sunny mountain"] }
              ],
              "links": [],
              "extra": {
                "ds": { "scale": 1.0, "offset": [0, 0] }
              }
            }
        """.trimIndent()

        val uiFp1 = DeduplicationEngine.computeWorkflowFingerprint(null, uiViewport1)
        val uiFp2 = DeduplicationEngine.computeWorkflowFingerprint(null, uiViewport2)
        val uiFpNoExtra = DeduplicationEngine.computeWorkflowFingerprint(null, uiNoExtra)
        val uiFpChanged = DeduplicationEngine.computeWorkflowFingerprint(null, uiPromptChanged)

        assertNotNull(uiFp1)
        assertEquals(uiFp1, uiFp2)
        assertEquals(uiFp1, uiFpNoExtra)
        assertNotEquals(uiFp1, uiFpChanged)

        // Handles non-standard JSON literals safely via JsonSanitizer
        val dirtyApi = """{"1":{"class_type":"KSampler","inputs":{"seed":7,"bad":NaN}},"workflow":undefined,}"""
        assertNotNull(DeduplicationEngine.computeWorkflowFingerprint(dirtyApi, null))
        assertNull(DeduplicationEngine.computeWorkflowFingerprint(null, "   "))
    }

    @Test
    fun `findDuplicateMatch enforces strict 4-tier priority across entire pool and respects excludeId`() {
        val sharedApi = """{"1":{"class_type":"UNETLoader","inputs":{"unet_name":"flux.safetensors"}}}"""
        val sharedFp = DeduplicationEngine.computeWorkflowFingerprint(sharedApi, null)

        val tier4Existing = PromptEntry(
            id = "p-tier4",
            title = "  Starlight   Lantern ",
            positivePrompt = "1girl,\n silver   hair",
        )
        val tier3Existing = PromptEntry(
            id = "p-tier3",
            title = "Different Title",
            positivePrompt = "different prompt",
            workflowApiJson = sharedApi,
            workflowFingerprint = sharedFp,
        )
        val tier2Existing = PromptEntry(
            id = "p-tier2",
            title = "Blog Post",
            positivePrompt = "unrelated",
            sourceUrl = "https://blog.example.org/gallery/showcase-1?ref=home",
        )
        val tier1Existing = PromptEntry(
            id = "p-tier1",
            title = "NSFW Mirror Item",
            positivePrompt = "unrelated 2",
            sourceUrl = "https://nsfw-mirror.example/images/42?foo=1",
        )

        // Put lower-priority matches FIRST in list to verify strict tier-by-tier precedence!
        val pool = listOf(tier4Existing, tier3Existing, tier2Existing, tier1Existing)

        val candidateAllTiers = PromptEntry(
            id = "cand",
            title = "starlight lantern",
            positivePrompt = "1girl, silver hair",
            sourceUrl = "https://mirror-a.example/images/42",
            workflowApiJson = sharedApi,
        )

        // Tier 1 beats Tier 3 & Tier 4 even though tier1Existing is last in pool
        val match1 = DeduplicationEngine.findDuplicateMatch(candidateAllTiers, pool)
        assertNotNull(match1)
        assertEquals("p-tier1", match1!!.existingPrompt.id)
        assertEquals(DuplicateMatchReason.CANONICAL_SOURCE_KEY, match1.reason)

        // Without Tier 1 match, Tier 2 (normalized URL) beats Tier 3 & Tier 4
        val candidateTier2 = candidateAllTiers.copy(
            sourceUrl = "https://BLOG.example.org:443/gallery/showcase-1/?utm_source=app&ref=home#sec",
        )
        val match2 = DeduplicationEngine.findDuplicateMatch(candidateTier2, pool)
        assertNotNull(match2)
        assertEquals("p-tier2", match2!!.existingPrompt.id)
        assertEquals(DuplicateMatchReason.NORMALIZED_SOURCE_URL, match2.reason)

        // Without Tier 1 & Tier 2 match, Tier 3 (workflow fingerprint) beats Tier 4
        val candidateTier3 = candidateAllTiers.copy(
            sourceUrl = "https://other.example/custom/999",
        )
        val match3 = DeduplicationEngine.findDuplicateMatch(candidateTier3, pool)
        assertNotNull(match3)
        assertEquals("p-tier3", match3!!.existingPrompt.id)
        assertEquals(DuplicateMatchReason.WORKFLOW_FINGERPRINT, match3.reason)

        // Without Tier 1, 2, 3 match, Tier 4 (title + positive) matches
        val candidateTier4 = candidateAllTiers.copy(
            sourceUrl = "",
            workflowApiJson = null,
            workflowFingerprint = null,
        )
        val match4 = DeduplicationEngine.findDuplicateMatch(candidateTier4, pool)
        assertNotNull(match4)
        assertEquals("p-tier4", match4!!.existingPrompt.id)
        assertEquals(DuplicateMatchReason.TITLE_AND_POSITIVE, match4.reason)

        // excludeId skips self
        assertNull(DeduplicationEngine.findDuplicateMatch(tier4Existing, listOf(tier4Existing), excludeId = "p-tier4"))

        // Blank positive prompt does not false-match on title alone
        val blankPositive = PromptEntry(id = "blank", title = "Untitled", positivePrompt = "")
        val existingBlank = PromptEntry(id = "existing-blank", title = "Untitled", positivePrompt = "")
        assertNull(DeduplicationEngine.findDuplicateMatch(blankPositive, listOf(existingBlank)))
    }

    @Test
    fun `remote workflow naming produces safe bounded source_id_slug json and detects exact and prefix conflicts`() {
        assertEquals("source_42_", DeduplicationEngine.remoteWorkflowIdPrefix("42"))
        assertEquals(
            "source_42_flux_krea_portrait.json",
            DeduplicationEngine.buildRemoteWorkflowFileName("42", "Flux Krea: Portrait!"),
        )
        assertEquals(
            "source_99_workflow.json",
            DeduplicationEngine.buildRemoteWorkflowFileName("99", "纯中文标题"),
        )

        val longName = DeduplicationEngine.buildRemoteWorkflowFileName(
            remoteItemId = "12345678",
            slugOrTitle = "a_very_long_comfyui_workflow_title_that_exceeds_sixty_characters_by_far",
        )
        assertTrue(longName.startsWith("source_12345678_"))
        assertTrue(longName.endsWith(".json"))
        assertTrue(longName.length <= 60, "Expected <= 60 chars, got ${longName.length}: $longName")

        val remoteFiles = listOf(
            ComfyRemoteWorkflowInfo(name = "source_42_old_title.json", path = "workflows/source_42_old_title.json", sizeBytes = 1024),
            ComfyRemoteWorkflowInfo(name = "Custom_Name.json", path = "workflows/Custom_Name.json", sizeBytes = 2048),
            ComfyRemoteWorkflowInfo(name = "source_420_other_item.json", path = "workflows/source_420_other_item.json", sizeBytes = 512),
        )

        // Prefix match catches renamed file with same item ID `42`, does NOT falsely match `420`!
        val prefixConflicts = DeduplicationEngine.findRemoteWorkflowConflicts(
            remoteFiles = remoteFiles,
            remoteItemId = "42",
            targetFileName = "source_42_new_title.json",
        )
        assertEquals(listOf("source_42_old_title.json"), prefixConflicts.map { it.name })

        // Case-insensitive exact filename match
        val exactConflicts = DeduplicationEngine.findRemoteWorkflowConflicts(
            remoteFiles = remoteFiles,
            remoteItemId = "999",
            targetFileName = "custom_name.json",
        )
        assertEquals(listOf("Custom_Name.json"), exactConflicts.map { it.name })
    }
}
