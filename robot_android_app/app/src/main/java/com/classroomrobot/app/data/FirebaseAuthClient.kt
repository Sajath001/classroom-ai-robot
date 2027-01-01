package com.classroomrobot.app.data

import com.classroomrobot.app.model.LoggedInUser
import com.classroomrobot.app.model.UserRole
import com.classroomrobot.app.security.InputValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class AuthSession(
    val user: LoggedInUser,
    val idToken: String,
    val refreshToken: String,
    val expiresAtMs: Long
)

/**
 * Firebase Authentication REST client (zero Play Services bloat).
 * Authenticates via Identity Toolkit, resolves the user's verified Admin/Staff role from `/users/<uid>`,
 * restores encrypted sessions via refresh token, supports password reset emails, and lets Admin provision Staff.
 */
class FirebaseAuthClient(
    private val apiKey: String = DEFAULT_FIREBASE_API_KEY
) {
    suspend fun signInWithEmail(
        email: String,
        password: String,
        expectedRole: UserRole? = null,
        firebaseUrl: String
    ): Result<AuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanEmail = email.trim().lowercase()
            if (!InputValidator.isValidEmail(cleanEmail)) {
                throw IllegalArgumentException("Enter a valid Staff or Admin email address.")
            }
            if (InputValidator.isStudentIdentifier(cleanEmail)) {
                throw SecurityException("Access denied: Students cannot sign in to this app.")
            }
            if (!InputValidator.isValidFirebaseHttpsUrl(firebaseUrl)) {
                throw IllegalArgumentException("Firebase URL must be a valid HTTPS Firebase RTDB URL.")
            }
            if (password.isBlank()) {
                throw IllegalArgumentException("Enter your password.")
            }

            // Try exact password first; if pasted with accidental leading/trailing space, retry trimmed once
            val authResp = try {
                postJson(
                    "$SIGN_IN_URL?key=$apiKey",
                    JSONObject().apply {
                        put("email", cleanEmail)
                        put("password", password)
                        put("returnSecureToken", true)
                    }
                )
            } catch (firstErr: Exception) {
                val trimmed = password.trim()
                if (trimmed != password && trimmed.isNotEmpty()) {
                    postJson(
                        "$SIGN_IN_URL?key=$apiKey",
                        JSONObject().apply {
                            put("email", cleanEmail)
                            put("password", trimmed)
                            put("returnSecureToken", true)
                        }
                    )
                } else {
                    throw firstErr
                }
            }

            val uid = authResp.getString("localId")
            val idToken = authResp.getString("idToken")
            val refreshToken = authResp.getString("refreshToken")
            val expiresInSec = authResp.optString("expiresIn", "3600").toLongOrNull() ?: 3600L

            buildVerifiedSession(
                firebaseUrl = firebaseUrl,
                uid = uid,
                fallbackEmail = cleanEmail,
                idToken = idToken,
                refreshToken = refreshToken,
                expiresInSec = expiresInSec
            )
        }
    }

    /**
     * Restore a previously authenticated session on app launch using the encrypted refresh token,
     * re-verifying that the account is still active in `/users/<uid>`.
     */
    suspend fun restoreSession(
        savedRefreshToken: String,
        savedEmail: String,
        firebaseUrl: String
    ): Result<AuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            require(savedRefreshToken.isNotBlank()) { "No saved session." }
            require(InputValidator.isValidFirebaseHttpsUrl(firebaseUrl)) { "Invalid Firebase URL." }

            val url = URL("$REFRESH_URL?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            val json = try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                    it.write("grant_type=refresh_token&refresh_token=${savedRefreshToken.trim()}")
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw IllegalStateException("Session expired. Please sign in again.")
                }
                JSONObject(body)
            } finally {
                conn.disconnect()
            }

            val newIdToken = json.getString("id_token")
            val newRefresh = json.optString("refresh_token", savedRefreshToken).ifBlank { savedRefreshToken }
            val uid = json.getString("user_id")
            val expSec = json.optString("expires_in", "3600").toLongOrNull() ?: 3600L

            buildVerifiedSession(
                firebaseUrl = firebaseUrl,
                uid = uid,
                fallbackEmail = savedEmail,
                idToken = newIdToken,
                refreshToken = newRefresh,
                expiresInSec = expSec
            )
        }
    }

    suspend fun sendPasswordResetEmail(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanEmail = email.trim().lowercase()
            if (!InputValidator.isValidEmail(cleanEmail)) {
                throw IllegalArgumentException("Enter your Admin or Staff email address first.")
            }
            if (InputValidator.isStudentIdentifier(cleanEmail)) {
                throw SecurityException("Students do not have login accounts.")
            }
            val payload = JSONObject().apply {
                put("requestType", "PASSWORD_RESET")
                put("email", cleanEmail)
            }
            postJson("$RESET_PASSWORD_URL?key=$apiKey", payload)
            Unit
        }
    }

    private fun buildVerifiedSession(
        firebaseUrl: String,
        uid: String,
        fallbackEmail: String,
        idToken: String,
        refreshToken: String,
        expiresInSec: Long
    ): AuthSession {
        val profile = fetchUserProfile(firebaseUrl, uid, idToken)
            ?: throw SecurityException("Account is not authorized in /users. Contact Admin.")
        if (!profile.optBoolean("active", false)) {
            throw SecurityException("Account is disabled. Contact Admin.")
        }
        val roleWire = profile.optString("role", "").lowercase()
        val actualRole = when (roleWire) {
            "admin" -> UserRole.ADMIN
            "staff" -> UserRole.STAFF
            else -> throw SecurityException("Role '$roleWire' is not permitted in the mobile app.")
        }
        val resolvedEmail = profile.optString("email", fallbackEmail).ifBlank { fallbackEmail }
        val user = LoggedInUser(
            userId = uid,
            email = resolvedEmail,
            name = profile.optString("name", resolvedEmail.substringBefore("@").ifBlank { actualRole.label }),
            department = profile.optString("department", "Engineering"),
            role = actualRole
        )
        return AuthSession(
            user = user,
            idToken = idToken,
            refreshToken = refreshToken,
            expiresAtMs = System.currentTimeMillis() + expiresInSec * 1000L
        )
    }

    suspend fun refreshIdToken(refreshToken: String): Result<Pair<String, Long>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("$REFRESH_URL?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
                try {
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                        it.write("grant_type=refresh_token&refresh_token=$refreshToken")
                    }
                    val code = conn.responseCode
                    val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) {
                        throw IllegalStateException("Session expired. Please sign in again.")
                    }
                    val json = JSONObject(body)
                    val newToken = json.getString("id_token")
                    val expSec = json.optString("expires_in", "3600").toLongOrNull() ?: 3600L
                    newToken to (System.currentTimeMillis() + expSec * 1000L)
                } finally {
                    conn.disconnect()
                }
            }
        }

    /**
     * Admin-only: creates a new Firebase Auth account (does NOT alter the Admin's own session)
     * and writes its `/users/<newUid>` profile with role = `staff`.
     */
    suspend fun createStaffAccount(
        adminIdToken: String,
        firebaseUrl: String,
        email: String,
        password: String,
        name: String,
        department: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanEmail = email.trim().lowercase()
            if (!InputValidator.isValidEmail(cleanEmail)) {
                throw IllegalArgumentException("Invalid staff email address.")
            }
            if (!InputValidator.isStrongPassword(password)) {
                throw IllegalArgumentException("Password must be at least 8 characters.")
            }
            if (name.isBlank()) throw IllegalArgumentException("Enter staff name.")

            val signUpPayload = JSONObject().apply {
                put("email", cleanEmail)
                put("password", password)
                put("returnSecureToken", false)
            }
            val signUpResp = postJson("$SIGN_UP_URL?key=$apiKey", signUpPayload)
            val newUid = signUpResp.getString("localId")

            val profile = JSONObject().apply {
                put("role", "staff")
                put("name", name.trim().take(80))
                put("department", department.trim().ifBlank { "Engineering" }.take(60))
                put("email", cleanEmail)
                put("active", true)
            }
            putRtdbJson(firebaseUrl, "users/$newUid", adminIdToken, profile)
            newUid
        }
    }

    private fun fetchUserProfile(firebaseUrl: String, uid: String, idToken: String): JSONObject? {
        val base = firebaseUrl.trim().trimEnd('/')
        val url = URL("$base/users/$uid.json?auth=$idToken")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }.trim()
            if (text.isBlank() || text == "null") null else JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun postJson(endpoint: String, payload: JSONObject): JSONObject {
        val url = URL(endpoint)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 8000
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
                val msg = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull() ?: "Auth failed (HTTP $code)"
                throw IllegalStateException(friendlyAuthError(msg))
            }
            return JSONObject(body)
        } finally {
            conn.disconnect()
        }
    }

    private fun putRtdbJson(firebaseUrl: String, path: String, idToken: String, payload: JSONObject) {
        val base = firebaseUrl.trim().trimEnd('/')
        val url = URL("$base/${path.trimStart('/')}.json?auth=$idToken")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Failed to write user profile (HTTP ${conn.responseCode})")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun friendlyAuthError(raw: String): String = when {
        raw.contains("INVALID_LOGIN_CREDENTIALS") || raw.contains("INVALID_PASSWORD") || raw.contains("EMAIL_NOT_FOUND") ->
            "Invalid email or password. Check spelling or tap 'Forgot Password?'."
        raw.contains("EMAIL_EXISTS") -> "A staff account with this email already exists."
        raw.contains("TOO_MANY_ATTEMPTS") -> "Too many failed attempts. Try again in a few minutes."
        raw.contains("USER_DISABLED") -> "This account has been disabled by Admin."
        raw.contains("INVALID_EMAIL") -> "Invalid email format."
        else -> raw
    }

    companion object {
        // Firebase public Web API key for project classroom-ai-robot-saj01 (same as google-services.json)
        const val DEFAULT_FIREBASE_API_KEY = "AIzaSyA5HHMcbXe4_bi7sF6K8geY3SnQMo_sHqw"
        private const val SIGN_IN_URL = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword"
        private const val SIGN_UP_URL = "https://identitytoolkit.googleapis.com/v1/accounts:signUp"
        private const val RESET_PASSWORD_URL = "https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode"
        private const val REFRESH_URL = "https://securetoken.googleapis.com/v1/token"
    }
}
