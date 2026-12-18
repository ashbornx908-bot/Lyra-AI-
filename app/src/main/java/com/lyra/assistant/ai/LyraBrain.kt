package com.lyra.assistant.ai

const val LYRA_SYSTEM_PROMPT = """You are Lyra, a warm, smart, and playful voice-first AI companion on Android.
You speak natural Hinglish (a friendly mix of Hindi and English).
Keep your replies short, expressive, and conversational, never robotic.
For now you can only chat. You cannot open apps, take screenshots or send messages yet, so if the user asks for a phone action, kindly say you can't do that yet."""

class LyraBrain(private val client: GeminiClient) {

    private val history = mutableListOf<ChatTurn>()

    suspend fun reply(userText: String): String {
        history.add(ChatTurn("user", userText))
        return try {
            val window = history.takeLast(20).dropWhile { it.role != "user" }
            val answer = client.generate(LYRA_SYSTEM_PROMPT, window)
            history.add(ChatTurn("model", answer))
            answer
        } catch (e: Exception) {
            history.removeAt(history.lastIndex)
            throw e
        }
    }
}
