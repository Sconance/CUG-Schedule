package com.sconance.cugschedule.ui

import android.webkit.WebView
import com.sconance.cugschedule.importer.schoolHost

internal enum class PageLayout(val label: String) {
    AUTO("自动适配"), PHONE("手机排版"), DESKTOP("电脑排版");

    fun wide(host: String) = this == DESKTOP || (this == AUTO &&
        host in setOf("i.cug.edu.cn", "jwgl.cug.edu.cn", "sfrz.cug.edu.cn"))
}

// Select the portal variant before navigation. A CSS viewport alone does not select the desktop site.
internal fun desktopAgent(original: String): String {
    val engine = Regex("Chrome/[0-9.]+").find(original)?.value ?: "Chrome/120.0.0.0"
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $engine Safari/537.36"
}

// Only adjust viewport metadata. Preserve the page, forms and navigation history.
internal fun WebView.fitPage(layout: PageLayout) {
    val host = schoolHost(url) ?: return
    if (width <= 0) return
    val wide = layout.wide(host)
    val cssWidth = width / resources.displayMetrics.density
    val desktopWidth = maxOf(1280, cssWidth.toInt())
    val target = if (wide) desktopWidth.toString() else "device-width"
    val scale = if (wide) cssWidth / desktopWidth else 1f
    val script = """
        (() => {
          if (location.hostname !== '$host' || !document.head) return;
          const metas = document.querySelectorAll('meta[name="viewport"]');
          let meta = metas[metas.length - 1];
          if (!meta) {
            meta = document.createElement('meta');
            meta.name = 'viewport';
            document.head.appendChild(meta);
          }
          const set = (width, scale) => {
            meta.content = 'width=' + width + ',initial-scale=' + scale +
                ',minimum-scale=0.1,maximum-scale=5,user-scalable=yes';
          };
          set('$target', $scale);
          if ($wide) requestAnimationFrame(() => {
            const full = Math.max(document.documentElement.scrollWidth, $desktopWidth);
            if (full > $desktopWidth && full <= 2400) set(full, $cssWidth / full);
          });
        })()
    """.trimIndent()
    evaluateJavascript(script, null)
}
