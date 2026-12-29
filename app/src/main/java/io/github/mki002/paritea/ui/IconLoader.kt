package io.github.mki002.paritea.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mki002.paritea.data.Connect
import io.github.mki002.paritea.data.Container
import io.github.mki002.paritea.data.Run
import io.github.mki002.paritea.data.Server
import io.github.mki002.paritea.data.Vm
import io.github.mki002.paritea.data.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * Real pictures of containers and VMs, kept on the phone once loaded.
 *
 * The API only names a container's picture. If that is a public address, it is loaded from there. Unraid's own
 * copies and all VM pictures sit behind the web sign-in, so they are fetched once right after signing in.
 */
object IconLoader {
    private val memory = HashMap<String, ImageBitmap>()
    private val failed = HashSet<String>()
    private val gate = Semaphore(4)
    private val web by lazy { Connect.client(null).newBuilder().followRedirects(true).followSslRedirects(true).build() }

    /** Changes when new pictures arrived, so that tiles look again. */
    var version by mutableIntStateOf(0)
        private set

    fun cached(key: String) = memory[key]
    fun keyOf(server: Server, c: Container) = "${server.id}/ct/${c.name}/${c.icon}"
    fun keyOf(server: Server, v: Vm) = "${server.id}/vm/${v.id}"

    suspend fun load(context: Context, server: Server, key: String, address: String?): ImageBitmap? {
        memory[key]?.let { return it }
        if (key in failed) return null
        val bitmap = gate.withPermit {
            withContext(Dispatchers.IO) {
                if (server.demo) fromDemo(context, key) else fromDisk(context, key) ?: address?.toHttpUrlOrNull()?.let { get(web, it, null) }?.let { keep(context, key, it) }
            }
        }
        val image = bitmap?.asImageBitmap()
        if (image != null) memory[key] = image else failed += key
        return image
    }

    /** True when this picture is neither here nor could be loaded. */
    suspend fun lacks(context: Context, server: Server, key: String, address: String?) = load(context, server, key, address) == null

    /** Fetches what only the signed-in web interface has. Returns how many pictures arrived. */
    suspend fun fetchSignedIn(context: Context, server: Server, cookie: String, cts: List<Container>, vms: List<Vm>): Int = withContext(Dispatchers.IO) {
        val http = Connect.client(server.certPin)
        val base = server.url.toHttpUrlOrNull() ?: return@withContext 0
        val wanted = cts.map { keyOf(server, it) to base.resolve("/state/plugins/dynamix.docker.manager/images/")!!.newBuilder().addPathSegment("${it.name}-icon.png").build() }.toMutableList()
        if (vms.isNotEmpty()) {
            val page = get(http, base.resolve("/plugins/dynamix.vm.manager/include/VMMachines.php?show=")!!, cookie)?.decodeToString().orEmpty()
            val pictures = vmPictures(page)
            for (v in vms) pictures[v.id.substringAfterLast(':')]?.let { base.resolve(it) }?.takeIf { it.host == base.host }?.let { wanted += keyOf(server, v) to it }
        }
        var arrived = 0
        for ((key, url) in wanted) {
            val image = get(http, url, cookie)?.let { keep(context, key, it) }?.asImageBitmap() ?: continue
            arrived++
            withContext(Dispatchers.Main) { memory[key] = image; failed -= key }
        }
        withContext(Dispatchers.Main) { if (arrived > 0) version++ }
        arrived
    }

    /** Reads which picture belongs to which VM from the list the web interface draws. */
    internal fun vmPictures(page: String): Map<String, String> = page.split("id='vm-").drop(1).mapNotNull { row ->
        val picture = Regex("<img src='([^']+)'").find(row)?.groupValues?.get(1) ?: return@mapNotNull null
        row.substringBefore('\'') to picture.replace("&#039;", "'").replace("&amp;", "&")
    }.toMap()

    private fun file(context: Context, key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, "icons").apply { mkdirs() }, hash)
    }

    /** The demo server's pictures are part of the app: demo/<name>.webp. */
    private fun fromDemo(context: Context, key: String) = runCatching {
        val name = key.split('/')[2].let { if (it == "win") "windows-11" else if (it == "ubu") "ubuntu-linux" else it }
        context.assets.open("demo/$name.webp").use { decode(it.readBytes()) }
    }.getOrNull()

    private fun fromDisk(context: Context, key: String) = file(context, key).takeIf { it.exists() }?.readBytes()?.let(::decode)

    private fun keep(context: Context, key: String, bytes: ByteArray): Bitmap? =
        decode(bytes)?.also { file(context, key).writeBytes(bytes) }

    private suspend fun get(http: OkHttpClient, url: HttpUrl, cookie: String?): ByteArray? = try {
        val request = Request.Builder().url(url).apply { if (cookie != null) header("Cookie", cookie) }.build()
        http.newCall(request).await().use { r -> if (r.isSuccessful && r.body.contentLength() < 4_000_000) r.body.bytes() else null }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (minOf(o.outWidth, o.outHeight) / (sample * 2) >= 144) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

private val HUES = listOf(0xFF7B3FA0, 0xFF2F6DB5, 0xFF1F7F86, 0xFFB0492C, 0xFF4D7A2A, 0xFFA23A5E, 0xFF55606B, 0xFF8A6417).map { Color(it) }
fun hue(name: String) = HUES[(name.fold(7) { a, c -> a * 31 + c.code } and 0x7fffffff) % HUES.size]

@Composable
private fun picture(server: Server, key: String, address: String?): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val image by produceState(IconLoader.cached(key), key, IconLoader.version) { value = IconLoader.load(context, server, key, address) }
    return image
}

@Composable
fun ContainerIcon(server: Server, c: Container, size: Dp, modifier: Modifier = Modifier, dot: Boolean = false, busy: Boolean = false) {
    val bitmap = picture(server, IconLoader.keyOf(server, c), c.icon)
    val y = hop(c.state to busy)
    Box(modifier.size(size).graphicsLayer { translationY = y * density }) {
        val look = Modifier.fillMaxSize().graphicsLayer { alpha = if (c.state == Run.OFF) .4f else 1f }
        if (bitmap != null) Image(bitmap, null, look, contentScale = ContentScale.Fit)
        else Box(look.clip(RoundedCornerShape(size * .24f)).background(hue(c.name)), Alignment.Center) {
            T(c.name.take(1).uppercase(), size = (size.value * .42f).sp, color = Color.White, bold = 700)
        }
        if (dot) Box(
            Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp).size(13.dp).clip(CircleShape)
                .background(Color(0xFFFF8C2F)).border(2.dp, pal.card, CircleShape),
        )
    }
}

@Composable
fun VmIcon(server: Server, v: Vm, size: Dp, busy: Boolean = false) {
    val bitmap = picture(server, IconLoader.keyOf(server, v), null)
    val y = hop(v.state to busy)
    val look = Modifier.size(size).graphicsLayer { translationY = y * density; alpha = if (v.state == Run.OFF) .4f else 1f }
    if (bitmap != null) Image(bitmap, null, look, contentScale = ContentScale.Fit)
    else Box(look.clip(RoundedCornerShape(size * .24f)).background(hue(v.name)), Alignment.Center) { Line(Icons.VMS, 22f, size * .56f, Color.White) }
}
