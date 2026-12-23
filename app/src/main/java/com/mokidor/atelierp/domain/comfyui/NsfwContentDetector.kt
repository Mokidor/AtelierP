package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.PromptImage

/**
 * Pure-Kotlin helper for Global NSFW Safe Mode filtering.
 * Contains ZERO hardcoded domains — site NSFW status is driven strictly by user configuration
 * ([DiscoverySiteConfig.isNsfwSite]).
 */
object NsfwContentDetector {

    private val nsfwTags = setOf(
        "nsfw",
        "r18",
        "r-18",
        "explicit",
        "adult",
        "18+",
    )

    private val nsfwWordRegex = Regex(
        pattern = """\b(?:nsfw|nude|naked|uncensored|explicit|r18)\b""",
        option = RegexOption.IGNORE_CASE,
    )

    fun isSiteHiddenBySafeMode(
        site: DiscoverySiteConfig,
        hideNsfw: Boolean,
    ): Boolean = hideNsfw && site.isNsfwSite

    fun isPromptLikelyNsfw(
        positivePrompt: String,
        tags: List<String>,
        explicitFlag: Boolean = false,
    ): Boolean {
        if (explicitFlag) return true
        if (tags.any { it.trim().lowercase() in nsfwTags }) return true
        if (positivePrompt.isNotBlank() && nsfwWordRegex.containsMatchIn(positivePrompt)) return true
        return false
    }

    fun isImageHiddenBySafeMode(
        image: PromptImage,
        parentPromptIsNsfw: Boolean,
        hideNsfw: Boolean,
    ): Boolean = hideNsfw && (image.isNsfw || parentPromptIsNsfw)
}
