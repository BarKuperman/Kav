package uk.noammm.kav.ext

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

// How Kav fetches: an https GET, carrying nothing of Kav's or the rider's (ExtApp.Http), and the same with an ETag, for
// GitHub's conditional requests: null when nothing changed since that ETag.
interface Fetch {
    // The body of an https GET, at most max bytes; throws IOException for anything else.
    fun get(url: String, max: Int): ByteArray

    class Got(val body: ByteArray, val etag: String)

    fun getIfChanged(url: String, max: Int, etag: String): Got?

    // The same with the rider's GitHub token, for a private repository: sent to GitHub's API only, never on a redirect.
    fun get(url: String, max: Int, token: String): ByteArray = get(url, max)
    fun getIfChanged(url: String, max: Int, etag: String, token: String): Got? = getIfChanged(url, max, etag)

    // Where an https GET is sent on, from its redirect, which isn't followed; throws IOException for any other answer.
    fun redirect(url: String): String = throw java.io.IOException("no redirects")
}

// A source on GitHub: its repository's latest release (GitHub's API, signed in only with the token the rider gave for a
// private repository) and the one bundle it carries.
object GitHub {
    const val API = "https://api.github.com"
    const val NO_RELEASE = "no such repository, or it has no release yet"
    const val TOKEN_REFUSED = "GitHub refused the token"
    // GitHub's API answering that this network has asked too often (403 or 429 with none left, or a time to wait).
    const val LIMITED = "GitHub is limiting requests from this network"
    const val SITE = "https://github.com"
    private val OWNER = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})")
    private val REPO = Regex("[A-Za-z0-9._-]{1,100}")
    // The add-source page on kavapp.link: in Hebrew at the root, in English under /en/.
    private val ADD_SOURCE_PATHS = setOf("/add-source", "/en/add-source")

    // "owner/repo" from what the rider typed or a link: owner/repo, github.com/owner/repo, an https GitHub address, or
    // an add-source link (kav://add-source?github=owner/repo, https://kavapp.link/add-source?github=..., or the English
    // page's https://kavapp.link/en/add-source?github=...). Null for anything else.
    fun repoOf(text: String): String? {
        val t = text.trim()
        val link = runCatching { URI(t) }.getOrNull()
        if (link != null && ((link.scheme == "kav" && link.host == "add-source") ||
                (link.scheme == "https" && link.host == "kavapp.link" && link.path?.trimEnd('/') in ADD_SOURCE_PATHS))) {
            val q = link.rawQuery.orEmpty().split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
            return q["github"]?.let(::plain)
        }
        val path = t.removePrefix("https://").removePrefix("http://").removePrefix("www.").let {
            if (it.startsWith("github.com/", ignoreCase = true)) it.substring("github.com/".length) else if (it.contains("://")) return null else it
        }
        return plain(path.trimEnd('/').removeSuffix(".git"))
    }

    // The first two parts of a path: a link into the repository (its releases, a file) names it too.
    private fun plain(p: String): String? {
        val parts = p.split('/')
        if (parts.size < 2) return null
        val (owner, repo) = parts[0] to parts[1]
        if (!OWNER.matches(owner) || !REPO.matches(repo) || repo == "." || repo == "..") return null
        return "$owner/$repo"
    }

    // The latest release: its tag and its one .kavb asset's address and file name. Null when nothing changed since
    // etag. With a token, the address is the asset's own in the API, as a private repository's files are fetched only
    // through it.
    class Release(val tag: String, val bundleUrl: String, val etag: String, val asset: String = "")

    // tag and asset: the release and bundle file name the phone has, for when the API is limiting this network (site).
    fun latest(fetch: Fetch, repo: String, etag: String = "", token: String = "", tag: String = "", asset: String = ""): Release? {
        val got = try { fetch.getIfChanged("$API/repos/$repo/releases/latest", 1 shl 20, etag, token) ?: return null } catch (e: java.io.IOException) {
            if (e.message == "HTTP 404") throw Registry.Refused(NO_RELEASE)
            if (e.message == LIMITED && token.isEmpty() && tag.isNotEmpty()) return site(fetch, repo, tag, asset, e)
            if (e.message == "HTTP 401" && token.isNotEmpty()) throw Registry.Refused(TOKEN_REFUSED) else throw e
        }
        val o = runCatching { JSONObject(String(got.body)) }.getOrElse { throw TrustError("GitHub's answer isn't readable") }
        val bundles = (o.optJSONArray("assets") ?: throw Registry.Refused("its latest release has no files")).objects()
            .filter { it.optString("name").lowercase().endsWith(Bundle.SUFFIX) }
        if (bundles.isEmpty()) throw Registry.Refused("its latest release has no .kavb bundle")
        if (bundles.size > 1) throw Registry.Refused("its latest release has more than one .kavb bundle")
        val url = bundles.single().optString(if (token.isEmpty()) "browser_download_url" else "url")
        if (!url.startsWith(if (token.isEmpty()) "https://" else "$API/")) throw TrustError("GitHub's answer isn't readable")
        return Release(o.optString("tag_name").take(100), url, got.etag, bundles.single().optString("name"))
    }

    // A public repository's latest release from GitHub's website, which the API's limit doesn't cover: its
    // releases/latest address redirects to the release's tag. The tag the phone has is nothing new (a file replaced
    // in the same release waits for the API); a newer one's bundle is at the release's download address, by the file
    // name the API last gave. Without that name, or without a tag in the redirect, the API's refusal stands.
    private fun site(fetch: Fetch, repo: String, tag: String, asset: String, limited: java.io.IOException): Release? {
        val to = runCatching { URI(fetch.redirect("$SITE/$repo/releases/latest")) }.getOrElse { throw limited }
        val path = "/$repo/releases/tag/"
        if (to.scheme != "https" || to.host != "github.com" || !to.path.orEmpty().startsWith(path, ignoreCase = true)) throw limited
        val now = to.path.substring(path.length).take(100)
        if (now.isEmpty()) throw limited
        if (now == tag) return null
        if (asset.isEmpty()) throw limited
        val file = URLEncoder.encode(asset, "UTF-8").replace("+", "%20")
        return Release(now, "$SITE/$repo/releases/download/${to.rawPath.substring(path.length)}/$file", "", asset)
    }
}
