package de.vertragsmanager.platform

import de.vertragsmanager.data.copyBounded
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal object GitHubUpdates {
    private const val repository = "TheSSJ/Vertragsmanager"
    private val versionPattern = Regex("""[vV]?([0-9]{1,9})\.([0-9]{1,9})(?:\.([0-9]{1,9}))?""")

    fun newerRelease(installed: String): String? {
        val connection = URL("https://api.github.com/repos/$repository/releases/latest")
            .openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Vertragsmanager")
            if (connection.responseCode != HttpsURLConnection.HTTP_OK) {
                throw IOException("GitHub responded with HTTP ${connection.responseCode}")
            }
            val response = ByteArrayOutputStream()
            connection.inputStream.use { copyBounded(it, response, 512L * 1024) }
            val tag = JSONObject(response.toString(Charsets.UTF_8.name())).getString("tag_name")
            return tag.takeIf { isNewer(tag, installed) }
        } finally {
            connection.disconnect()
        }
    }

    fun releaseUrl(tag: String): String {
        require(versionPattern.matches(tag))
        return "https://github.com/$repository/releases/tag/$tag"
    }

    fun isNewer(tag: String, installed: String): Boolean {
        val latest = versionParts(tag)
        val current = versionParts(installed)
        for (i in latest.indices) {
            if (latest[i] != current[i]) return latest[i] > current[i]
        }
        return false
    }

    private fun versionParts(version: String): List<Int> {
        val match = requireNotNull(versionPattern.matchEntire(version)) { "Unsupported release version" }
        return match.groupValues.drop(1).map { if (it.isEmpty()) 0 else it.toInt() }
    }
}
