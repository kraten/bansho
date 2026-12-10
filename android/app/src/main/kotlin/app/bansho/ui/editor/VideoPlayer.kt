package app.bansho.ui.editor

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.bansho.R
import app.bansho.model.Links
import app.bansho.model.WebElement
import app.bansho.ui.components.TextAction
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone

/**
 * A YouTube video playing over the page, in YouTube's own player. It goes
 * online only now that play was pressed, through YouTube's privacy-enhanced
 * address, and anything in it that would lead elsewhere opens outside.
 */
@Composable
internal fun VideoPlayer(card: WebElement, onOpenOutside: (String) -> Unit, onClose: () -> Unit) {
    val video = Links.youTubeId(card.url) ?: return
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.padding(24.dp)) {
            // As wide as the screen allows with room for its words, the picture kept at sixteen by nine.
            val wide = minOf(maxWidth, (maxHeight - 72.dp) * (16f / 9f), 1100.dp)
            Column(Modifier.width(wide).clip(Corners.Card).background(Tone.Surface)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                    YouTubeFrame(video, onOpenOutside)
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        card.title.ifEmpty { card.site },
                        style = BanshoType.Action,
                        color = Tone.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextAction(stringResource(R.string.video_open_outside), { onOpenOutside(card.url) }, color = Tone.Ink, icon = BanshoIcons.Outside)
                    TextAction(stringResource(R.string.panel_close), onClose, color = Tone.Accent, icon = BanshoIcons.Close)
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeFrame(video: String, onOpenOutside: (String) -> Unit) {
    AndroidView(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(AndroidColor.BLACK)
                // YouTube's player is a script; it needs nothing else of the device.
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        // The player itself loads in its frame; anything else it would open goes to the browser.
                        if (!request.isForMainFrame) return false
                        val url = request.url.toString()
                        if (Links.isWeb(url)) onOpenOutside(url)
                        return true
                    }
                }
                // YouTube asks an app's player to say which app it is in: its address is the app's own name.
                loadDataWithBaseURL("https://${context.packageName}", playerPage(video), "text/html", "utf-8", null)
            }
        },
        onRelease = { view ->
            view.stopLoading()
            view.destroy()
        },
    )
}

/** The page the player sits in: YouTube's privacy-enhanced player, filling it, starting at once. */
internal fun playerPage(video: String): String {
    require(Regex("[A-Za-z0-9_-]{11}").matches(video)) { "not a video" }
    return """
        <!DOCTYPE html><html><head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}iframe{border:0;width:100%;height:100%}</style>
        </head><body>
        <iframe src="https://www.youtube-nocookie.com/embed/$video?autoplay=1&playsinline=1&fs=0&rel=0"
          allow="autoplay; encrypted-media; picture-in-picture" referrerpolicy="strict-origin-when-cross-origin"></iframe>
        </body></html>
    """.trimIndent()
}
