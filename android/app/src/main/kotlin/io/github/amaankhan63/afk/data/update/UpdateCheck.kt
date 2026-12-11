package io.github.amaankhan63.afk.data.update

import io.github.amaankhan63.afk.BuildConfig
import io.github.amaankhan63.afk.di.AppScope
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** Where GitHub says which release is the latest. */
const val LATEST_RELEASE_API = "https://api.github.com/repos/Amaan2210/afk/releases/latest"

/** A release newer than this app: its [version] (no `v`) and the page with its APK. */
data class NewRelease(val version: String, val url: String)

@Serializable
private data class GithubRelease(
    @SerialName("tag_name") val tag: String,
    @SerialName("html_url") val url: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false
)

private val JSON = Json { ignoreUnknownKeys = true }

/**
 * Asks GitHub once per run of the app whether a newer release is out; [newRelease] holds it, or
 * null. No network, GitHub down, or an answer not understood: null, and nothing is said.
 */
@Singleton
class UpdateCheck internal constructor(
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val current: String,
    private val url: String
) {
    @Inject constructor(client: OkHttpClient, @AppScope scope: CoroutineScope) : this(
        client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build(),
        scope,
        BuildConfig.VERSION_NAME,
        LATEST_RELEASE_API
    )

    private val asked = AtomicBoolean(false)
    private val found = MutableStateFlow<NewRelease?>(null)

    val newRelease: StateFlow<NewRelease?> = found

    /** Asks, the first time it is called; later calls do nothing. */
    fun checkOnce() {
        if (!asked.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) { found.value = latest() }
    }

    internal fun latest(): NewRelease? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .build()
        val body = try {
            client.newCall(request).execute().use {
                if (it.isSuccessful) it.body.string() else null
            }
        } catch (e: IOException) {
            null
        } ?: return null
        val release = try {
            JSON.decodeFromString(GithubRelease.serializer(), body)
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (release.draft || release.prerelease) return null
        val version = release.tag.removePrefix("v")
        return if (isNewer(version, current)) NewRelease(version, release.url) else null
    }
}

/** Whether [candidate] is a later `major.minor.patch` than [current]; false if either is not one. */
internal fun isNewer(candidate: String, current: String): Boolean {
    val a = parts(candidate) ?: return false
    val b = parts(current) ?: return false
    for (i in 0 until 3) {
        if (a[i] != b[i]) return a[i] > b[i]
    }
    return false
}

private fun parts(version: String): List<Int>? {
    val numbers = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
    return numbers.takeIf { it.size == 3 }
}
