package com.matrixstudio.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.matrixstudio.data.DiagLog
import com.matrixstudio.importer.ImportRequest

/** Opens on Glyph Museum's search, filtered to Phone (4a) / (4a) Pro designs (13×13). */
private const val MUSEUM_HOME = "https://app.glyphmuseum.com/search?res=4a"
private const val MUSEUM_ORIGIN = "https://app.glyphmuseum.com"
private val MUSEUM_HOSTS = setOf("app.glyphmuseum.com", "glyphmuseum.com", "www.glyphmuseum.com")

/**
 * Glyph Museum inside the app. Its "Download" button builds the file in the page (a Blob) and clicks
 * a hidden link; this script catches that link and hands the file to the app, which opens the import
 * screen. Nothing is written to Downloads.
 */
private const val CATCH_DOWNLOADS_JS = """
(function () {
  if (window.__matrixStudioHooked) return;
  window.__matrixStudioHooked = true;
  function send(name, blob) {
    if (!window.MatrixStudio) return; // bridge only exists on Glyph Museum's own pages
    var reader = new FileReader();
    reader.onload = function () {
      var s = String(reader.result);
      var b64 = s.substring(s.indexOf(',') + 1);
      if (MatrixStudio.postMessage) {
        MatrixStudio.postMessage(JSON.stringify({ name: name || 'glyph', mime: blob.type || '', data: b64 }));
      } else {
        MatrixStudio.onDownload(name || 'glyph', blob.type || '', b64);
      }
    };
    reader.readAsDataURL(blob);
  }
  function grab(a) {
    if (!a || !a.download) return false;
    var href = a.href || '';
    if (href.indexOf('blob:') !== 0 && href.indexOf('data:') !== 0) return false;
    fetch(href).then(function (r) { return r.blob(); }).then(function (b) { send(a.download, b); });
    return true;
  }
  var origClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () { if (!grab(this)) return origClick.call(this); };
  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
    if (a && grab(a)) { e.preventDefault(); e.stopPropagation(); }
  }, true);
})();
"""

/**
 * Phone (4a) Pro only. Glyph Museum mixes Phone (3) (25×25) and Phone (4a) (13×13) designs:
 * - Home and search pages always carry the site's own "res=4a" filter; section pages ("See all") are
 *   sent to the filtered search with the same sort. The Phone (3) filter options are hidden.
 * - Pages the site can't filter (profiles, packs) are filtered here: each preview canvas is measured
 *   (13 or 25 dots across) and Phone (3) cards are hidden. A Phone (3) post page shows a notice.
 */
private const val FOUR_A_ONLY_JS = """
(function () {
  if (window.__matrixStudio4a) return;
  window.__matrixStudio4a = true;
  var SECTION_SORT = { featured: 'featured', trending: 'trending', recent: 'latest', latest: 'latest', popular: 'liked', liked: 'liked' };
  function fixUrl() {
    var u = new URL(location.href);
    if (u.pathname === '/' || u.pathname === '') { location.replace('/search?res=4a'); return true; }
    var m = u.pathname.match(/^\/section\/([^\/]+)/);
    if (m) { location.replace('/search?res=4a&sort=' + (SECTION_SORT[m[1]] || 'liked')); return true; }
    if (u.pathname.indexOf('/search') === 0 && u.searchParams.get('res') !== '4a') {
      u.searchParams.set('res', '4a'); location.replace(u.pathname + '?' + u.searchParams.toString()); return true;
    }
    return false;
  }
  ['pushState', 'replaceState'].forEach(function (k) {
    var orig = history[k];
    history[k] = function () { var r = orig.apply(this, arguments); setTimeout(fixUrl, 0); return r; };
  });
  window.addEventListener('popstate', function () { setTimeout(fixUrl, 0); });
  if (fixUrl()) return;

  function dotsAcross(cv) {
    try {
      var g = cv.getContext('2d'); var w = cv.width, h = cv.height, best = 0;
      [0.5, 0.47, 0.53].forEach(function (fy) {
        var d = g.getImageData(0, Math.floor(h * fy), w, 1).data, n = 0, prev = false;
        for (var x = 0; x < w; x++) {
          var on = d[x * 4 + 3] > 0 && (d[x * 4] + d[x * 4 + 1] + d[x * 4 + 2]) > 45;
          if (on && !prev) n++; prev = on;
        }
        if (n > best) best = n;
      });
      return best;
    } catch (e) { return 0; }
  }
  function cardOf(cv) {
    var e = cv;
    while (e.parentElement && e.parentElement.querySelectorAll('canvas[aria-label="Glyph matrix preview"]').length === 1) e = e.parentElement;
    return e;
  }
  function sweep() {
    // Hide the Phone (3) filter choices and the "remove 4a" chip.
    document.querySelectorAll('button').forEach(function (b) {
      var t = (b.innerText || '') + ' ' + (b.getAttribute('aria-label') || '');
      if (/Phone 3|25 . 25|Remove 4a/i.test(t) && b.style.display !== 'none') b.style.display = 'none';
    });
    var onPost = /^\/post\//.test(location.pathname);
    var all = document.querySelectorAll('canvas[aria-label="Glyph matrix preview"]');
    all.forEach(function (cv, i) {
      if (cv.dataset.ms4a) return;
      var n = dotsAcross(cv);
      if (n === 0) return; // not drawn yet
      cv.dataset.ms4a = n > 18 ? 'p3' : '4a';
      if (cv.dataset.ms4a !== 'p3') return;
      if (onPost && i === 0) {
        if (!document.getElementById('ms4a-note')) {
          var note = document.createElement('div');
          note.id = 'ms4a-note';
          note.textContent = 'This design is for Phone (3) (25 × 25), not your Phone (4a) Pro.';
          note.style.cssText = 'margin:12px 24px;padding:12px 16px;border-radius:16px;background:#2a0d0f;color:#fff;font:14px sans-serif';
          var main = document.querySelector('main'); if (main) main.prepend(note);
        }
      } else {
        cardOf(cv).style.display = 'none';
      }
    });
  }
  new MutationObserver(function () { clearTimeout(window.__ms4aT); window.__ms4aT = setTimeout(sweep, 150); })
    .observe(document.documentElement, { childList: true, subtree: true });
  setInterval(sweep, 1000);
})();
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MuseumScreen(onClose: () -> Unit, onFile: (ImportRequest) -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableStateOf(0f) }
    val main = remember { Handler(Looper.getMainLooper()) }

    BackHandler {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else onClose()
    }
    DisposableEffect(Unit) {
        onDispose {
            webView?.destroy()
            webView = null
        }
    }

    Column(Modifier.fillMaxSize().background(Palette.Black).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AppPill("← Back", onClose)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                DotText("MUSEUM", dot = 3.dp, accentFirst = true)
                Text("Phone (4a) Pro designs only · Open one › Download › JSON", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
        }
        if (progress in 0.01f..0.99f) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = Palette.Red, trackColor = Palette.Line)
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                // Debug builds only: lets the page be inspected from a computer (chrome://inspect).
                if (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                    WebView.setWebContentsDebuggingEnabled(true)
                }
                WebView(ctx).apply {
                    // MATCH_PARENT, not Compose's default WRAP_CONTENT: with wrap_content the page's
                    // "100dvh" is 0 and Glyph Museum's dialogs (Download menu) collapse to 2 px.
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = true
                    val deliver: (ByteArray, String) -> Unit = { bytes, name ->
                        DiagLog.add(ctx, "[Museum] caught download (${bytes.size} bytes)")
                        onFile(ImportRequest.FromBytes(bytes, name))
                    }
                    // Audit M9: only Glyph Museum's own main frame can reach the bridge.
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                        WebViewCompat.addWebMessageListener(this, "MatrixStudio", setOf(MUSEUM_ORIGIN)) { _, message, _, isMainFrame, _ ->
                            if (!isMainFrame) return@addWebMessageListener
                            val file = parseDownload(message.data) ?: return@addWebMessageListener
                            deliver(file.first, file.second)
                        }
                    } else {
                        // Old WebView: classic bridge, accepted only while a Glyph Museum page is shown.
                        val view = this
                        addJavascriptInterface(
                            MuseumBridge { bytes, name ->
                                main.post {
                                    if (Uri.parse(view.url ?: "").host in MUSEUM_HOSTS) deliver(bytes, name)
                                }
                            },
                            "MatrixStudio",
                        )
                    }
                    webChromeClient = object : android.webkit.WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            progress = newProgress / 100f
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val host = request.url.host ?: return false
                            if (host in MUSEUM_HOSTS) return false
                            // Anything else (sign-in, Discord, store links) opens in the phone's browser.
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                            return true
                        }

                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                            view.evaluateJavascript(CATCH_DOWNLOADS_JS, null)
                            if (Uri.parse(url ?: "").host in MUSEUM_HOSTS) view.evaluateJavascript(FOUR_A_ONLY_JS, null)
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            view.evaluateJavascript(CATCH_DOWNLOADS_JS, null)
                            if (Uri.parse(url ?: "").host in MUSEUM_HOSTS) view.evaluateJavascript(FOUR_A_ONLY_JS, null)
                        }
                    }
                    loadUrl(MUSEUM_HOME)
                    webView = this
                }
            },
        )
    }
}

private const val MAX_DOWNLOAD_BYTES = 40 * 1024 * 1024

/** {"name","mime","data"(base64)} from the page script → (bytes, file name), or null if invalid. */
private fun parseDownload(json: String?): Pair<ByteArray, String>? {
    if (json == null || json.length > MAX_DOWNLOAD_BYTES * 2) return null
    return runCatching {
        val o = org.json.JSONObject(json)
        val bytes = Base64.decode(o.getString("data"), Base64.DEFAULT)
        if (bytes.isEmpty() || bytes.size > MAX_DOWNLOAD_BYTES) return null
        val mime = o.optString("mime")
        bytes to o.optString("name").ifBlank { if (mime.contains("json")) "glyph.json" else "glyph" }
    }.getOrNull()
}

/** Fallback bridge for WebViews without WEB_MESSAGE_LISTENER (checked against the page host). */
private class MuseumBridge(private val onFile: (ByteArray, String) -> Unit) {
    @JavascriptInterface
    fun onDownload(name: String, mime: String, base64: String) {
        val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return
        if (bytes.isEmpty() || bytes.size > 40 * 1024 * 1024) return
        onFile(bytes, name.ifBlank { if (mime.contains("json")) "glyph.json" else "glyph" })
    }
}
