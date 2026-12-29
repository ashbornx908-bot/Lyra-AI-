package com.lyra.assistant.actions

import android.content.Context
import android.util.Log
import com.lyra.assistant.ai.EmotionParser
import com.lyra.assistant.ai.GeminiClient
import com.lyra.assistant.ai.LyraAction
import com.lyra.assistant.ai.LyraBrainResult
import com.lyra.assistant.ai.LyraEmotion
import com.lyra.assistant.ai.YouTubeAgentRouter
import com.lyra.assistant.automation.ScreenCaptureResult
import com.lyra.assistant.automation.ScreenshotTool
import com.lyra.assistant.music.BackgroundMusicService
import com.lyra.assistant.overlay.ScreenCapturePermissionActivity

data class ActionRouteOutcome(
    val handled: Boolean = false,
    val closeOrb: Boolean = false,
    /** Non-null only when the action produced an updated reply to display/speak (e.g., error or screen vision result). */
    val overrideReply: String? = null,
    val overrideEmotion: LyraEmotion? = null
)

/**
 * Autonomous Action Router for structured [LyraBrainResult] responses.
 * Dispatches PLAY_MUSIC, PLAY_YOUTUBE, OPEN_APP, SCREEN_VISION, CLOSE_ORB, and TERMUX_CMD
 * to their matching Kotlin handlers with safe fallbacks so failures never crash the app or
 * disable LyraWakeWordService.
 */
object LyraActionRouter {

    private const val TAG = "LYRA_ROUTER"

    suspend fun execute(
        context: Context,
        result: LyraBrainResult,
        apiKey: String? = null
    ): ActionRouteOutcome {
        val action = result.resolvedAction
        if (action == LyraAction.NONE) {
            return ActionRouteOutcome(handled = false)
        }
        Log.d(TAG, "Routing action=$action params=${result.params}")
        return try {
            when (action) {
                LyraAction.NONE -> ActionRouteOutcome(handled = false)

                LyraAction.CLOSE_ORB -> ActionRouteOutcome(handled = true, closeOrb = true)

                LyraAction.PLAY_MUSIC -> {
                    val query = result.param("query", "song", "appName").trim()
                    if (query.isEmpty()) {
                        ActionRouteOutcome(
                            handled = true,
                            overrideReply = "Boss, kaunsa gaana bajaoon? Naam bata do na.",
                            overrideEmotion = LyraEmotion.CARING
                        )
                    } else {
                        val status = BackgroundMusicService.play(context, query)
                        if (status.startsWith("error:")) {
                            ActionRouteOutcome(
                                handled = true,
                                overrideReply = "Oops Boss, '$query' play nahi ho paaya.",
                                overrideEmotion = LyraEmotion.CARING
                            )
                        } else {
                            ActionRouteOutcome(handled = true)
                        }
                    }
                }

                LyraAction.PLAY_YOUTUBE -> {
                    val query = result.param("query", "video", "song").trim()
                    if (query.isEmpty()) {
                        ActionRouteOutcome(
                            handled = true,
                            overrideReply = "YouTube par kya play karoon Boss?",
                            overrideEmotion = LyraEmotion.CARING
                        )
                    } else {
                        val msg = YouTubeAgentRouter.launchYouTubeDirectPlay(context, query)
                        if (msg.contains("nahi ho paaya", ignoreCase = true)) {
                            ActionRouteOutcome(
                                handled = true,
                                overrideReply = msg,
                                overrideEmotion = LyraEmotion.CARING
                            )
                        } else {
                            ActionRouteOutcome(handled = true)
                        }
                    }
                }

                LyraAction.OPEN_APP -> {
                    val appName = result.param("appName", "app", "query").trim()
                    if (appName.isEmpty()) {
                        ActionRouteOutcome(
                            handled = true,
                            overrideReply = "Kaunsa app kholna hai Boss?",
                            overrideEmotion = LyraEmotion.CARING
                        )
                    } else {
                        val opened = PhoneActions.launchAppByName(context, appName)
                        if (opened != null) {
                            ActionRouteOutcome(handled = true)
                        } else {
                            ActionRouteOutcome(
                                handled = true,
                                overrideReply = "Sorry Boss, '$appName' phone mein nahi mila.",
                                overrideEmotion = LyraEmotion.CARING
                            )
                        }
                    }
                }

                LyraAction.SCREEN_VISION -> handleScreenVision(context, result, apiKey)

                LyraAction.TERMUX_CMD -> {
                    val cmd = result.param("command", "cmd", "query").trim()
                    val status = TermuxBridge.runCommand(context, cmd)
                    if (status.contains("nahi", ignoreCase = true) || status.contains("missing", ignoreCase = true)) {
                        ActionRouteOutcome(
                            handled = true,
                            overrideReply = status,
                            overrideEmotion = LyraEmotion.CARING
                        )
                    } else {
                        ActionRouteOutcome(handled = true)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Action $action failed safely", e)
            ActionRouteOutcome(
                handled = true,
                overrideReply = "Oops Boss, yeh kaam abhi nahi ho paaya — thodi der mein phir try karte hain.",
                overrideEmotion = LyraEmotion.CARING
            )
        }
    }

    private suspend fun handleScreenVision(
        context: Context,
        result: LyraBrainResult,
        apiKey: String?
    ): ActionRouteOutcome {
        val question = result.param("query", "prompt").ifBlank {
            "Is screen par jo dikh raha hai use short, sweet Hinglish mein explain karo."
        }
        return when (val shot = ScreenshotTool.captureCompressedJpeg(context)) {
            is ScreenCaptureResult.Success -> {
                if (apiKey.isNullOrBlank()) {
                    ActionRouteOutcome(
                        handled = true,
                        overrideReply = "Screen dekh li, par explain karne ke liye Gemini API key chahiye Boss.",
                        overrideEmotion = LyraEmotion.CARING
                    )
                } else {
                    val raw = GeminiClient(apiKey).generateWithImage(
                        systemPrompt = "You are Lyra, a sweet caring Hinglish girlfriend-style AI. Describe the screen briefly in 1–2 short spoken sentences. Never read passwords, PINs, or OTPs.",
                        promptText = question,
                        jpegBytes = shot.jpegBytes
                    )
                    val parsed = EmotionParser.parse(raw)
                    ActionRouteOutcome(
                        handled = true,
                        overrideReply = parsed.cleanText.ifBlank { "Screen dekh li Boss!" },
                        overrideEmotion = parsed.emotion
                    )
                }
            }
            is ScreenCaptureResult.PermissionMissing -> {
                // Offer MediaProjection screen share if user specifically asked to share, else explain Accessibility
                val wantsLiveShare = question.lowercase().contains("share")
                if (wantsLiveShare) {
                    runCatching { ScreenCapturePermissionActivity.launch(context) }
                }
                ActionRouteOutcome(
                    handled = true,
                    overrideReply = shot.message,
                    overrideEmotion = LyraEmotion.CARING
                )
            }
            is ScreenCaptureResult.Failure -> {
                ActionRouteOutcome(
                    handled = true,
                    overrideReply = shot.message,
                    overrideEmotion = LyraEmotion.CARING
                )
            }
        }
    }

    private fun LyraBrainResult.param(vararg keys: String): String {
        for (k in keys) {
            params[k]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            params.entries.firstOrNull { it.key.equals(k, ignoreCase = true) }?.value?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return ""
    }
}
