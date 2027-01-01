package com.classroomrobot.app.data

import com.classroomrobot.app.BuildConfig
import com.classroomrobot.app.model.LessonDay
import com.classroomrobot.app.model.LessonPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

data class GeminiQaResponse(
    val answer: String,
    val detectedLang: String,
    val replyLang: String
)

/**
 * Lightweight Gemini REST client for live bilingual (Tamil / English / Tanglish) Q&A
 * inside the Classroom AI Robot Android app. Reads its API key strictly from BuildConfig
 * (loaded from gitignored `local.properties` at build time).
 */
class GeminiApiClient(
    private val apiKey: String = BuildConfig.GEMINI_API_KEY,
    private val model: String = BuildConfig.GEMINI_MODEL.ifBlank { "gemini-3.5-flash-lite" }
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank() && apiKey != "your_gemini_api_key_here"

    suspend fun askBilingualQuestion(
        question: String,
        languageMode: String = "auto"
    ): Result<GeminiQaResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanQ = question.trim().take(500)
            require(cleanQ.isNotBlank()) { "Enter a question first." }
            check(isConfigured) { "Gemini API key is not configured in local.properties." }

            val hasTamilScript = cleanQ.any { it in '\u0B80'..'\u0BFF' }
            val isTanglish = listOf("enna", "epdi", "eppadi", "panna", "podanum", "sollu", "irukku")
                .any { cleanQ.lowercase().contains(it) }
            val detectedLang = if (hasTamilScript || isTanglish) "ta" else "en"
            val replyLang = when (languageMode.lowercase()) {
                "tamil" -> "ta"
                "english" -> "en"
                else -> detectedLang
            }

            val langInstruction = when (replyLang) {
                "ta" -> "Reply in clear, natural spoken Tamil (தமிழ்) script in 2-4 concise sentences. Keep technical terms (PWM, GPIO, LED, Resistor) simple."
                else -> "Reply in clear, student-friendly Indian English in 2-4 concise sentences."
            }

            val payload = JSONObject().apply {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                "You are the Classroom AI Robot tutor assistant. $langInstruction"
                            )
                        )
                    )
                )
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", cleanQ))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().put("temperature", 0.35)
                )
            }

            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12_000
                readTimeout = 20_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                    it.write(payload.toString())
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val errMsg = runCatching {
                        JSONObject(body).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "Gemini HTTP $code"
                    throw IllegalStateException(errMsg)
                }

                val json = JSONObject(body)
                val answerText = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text", "")
                    ?.trim()
                    .orEmpty()
                check(answerText.isNotBlank()) { "Gemini returned an empty answer." }

                val finalReplyLang = if (answerText.any { it in '\u0B80'..'\u0BFF' }) "ta" else replyLang
                GeminiQaResponse(
                    answer = answerText,
                    detectedLang = detectedLang,
                    replyLang = finalReplyLang
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun generateLessonPlan(
        title: String,
        syllabusContent: String
    ): Result<LessonPlan> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanContent = syllabusContent.trim().take(20_000)
            require(cleanContent.isNotBlank()) { "Syllabus content cannot be empty." }
            check(isConfigured) { "Gemini API key is not configured in local.properties." }

            val prompt = """
                Convert the following course syllabus into a structured JSON day-by-day teaching schedule for a classroom robot.
                Return strictly JSON with this exact schema:
                {"course_title": "string", "days": [{"day": 1, "topic": "string", "key_points": ["point 1", "point 2"], "quiz_question": "string"}]}
                Keep each key_point concise (1-2 spoken sentences suitable for classroom TTS). Create 3 to 7 practical days covering the syllabus.

                COURSE TITLE: ${title.ifBlank { "Course Syllabus" }}
                SYLLABUS:
                $cleanContent
            """.trimIndent()

            val payload = JSONObject().apply {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                "You are an expert engineering professor creating a clear, day-by-day spoken classroom lesson plan. Output valid JSON only."
                            )
                        )
                    )
                )
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", 0.3)
                        .put("responseMimeType", "application/json")
                )
            }

            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                    it.write(payload.toString())
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val errMsg = runCatching {
                        JSONObject(body).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "Gemini HTTP $code"
                    throw IllegalStateException(errMsg)
                }

                val rawText = JSONObject(body).optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text", "")
                    ?.trim()
                    .orEmpty()
                val cleaned = rawText
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()
                val startIdx = cleaned.indexOf('{')
                val endIdx = cleaned.lastIndexOf('}')
                check(startIdx >= 0 && endIdx > startIdx) { "Gemini did not return valid lesson plan JSON." }
                val planJson = JSONObject(cleaned.substring(startIdx, endIdx + 1))

                val daysArr = planJson.optJSONArray("days") ?: JSONArray()
                val days = (0 until daysArr.length()).mapNotNull { i ->
                    val d = daysArr.optJSONObject(i) ?: return@mapNotNull null
                    val ptsArr = d.optJSONArray("key_points")
                    val pts = if (ptsArr == null) emptyList() else (0 until ptsArr.length())
                        .mapNotNull { j -> ptsArr.optString(j).takeIf { it.isNotBlank() } }
                    LessonDay(
                        day = d.optInt("day", i + 1),
                        topic = d.optString("topic", "Day ${i + 1}"),
                        keyPoints = pts,
                        quizQuestion = d.optString("quiz_question", ""),
                        completed = false
                    )
                }
                check(days.isNotEmpty()) { "Generated lesson plan contained no days." }

                LessonPlan(
                    courseTitle = planJson.optString("course_title", title.ifBlank { "Course Plan" }),
                    currentDayIndex = 0,
                    days = days,
                    updatedAt = Instant.now().toString()
                )
            } finally {
                conn.disconnect()
            }
        }
    }
}
