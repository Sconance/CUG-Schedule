package com.sconance.cugschedule.ui

import android.webkit.WebView
import com.sconance.cugschedule.importer.schoolHost

internal enum class PageLayout(val label: String) {
    AUTO("自动适配"), PHONE("手机排版"), DESKTOP("电脑排版");

    fun wide(host: String, path:String="") = this == DESKTOP || (this == AUTO &&
        (host=="i.cug.edu.cn" || (host=="jwgl.cug.edu.cn" && !path.startsWith("/jwglxt/schedule/") && !path.contains("login",true))))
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
    val wide = layout.wide(host,android.net.Uri.parse(url).path.orEmpty())
    if(layout==PageLayout.AUTO && !wide) {
        evaluateJavascript("""(()=>{const m=document.querySelector('meta[name="viewport"]'); if(m && m.dataset.cugInitial!==undefined){m.content=m.dataset.cugInitial;delete m.dataset.cugInitial;} })()""",null)
        return
    }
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
          if(meta.dataset.cugInitial===undefined) meta.dataset.cugInitial=meta.content;
          const set = (width, scale) => {
            meta.content = 'width=' + width + ',initial-scale=' + scale +
                ',minimum-scale=0.1,maximum-scale=5,user-scalable=yes';
          };
          set('$target', $scale);
          if ($wide) {
            let touched=false;
            const stop=()=>{touched=true};
            document.addEventListener("touchstart",stop,{once:true});
            const measure=()=>{
            if(touched || !meta.isConnected || !meta.content.startsWith("width=$target,"))return;
            const full = Math.max(document.documentElement.scrollWidth, $desktopWidth);
            if (full > $desktopWidth && full <= 2400) set(full, $cssWidth / full);
            };
            requestAnimationFrame(measure);setTimeout(measure,600);setTimeout(measure,1700);
            setTimeout(()=>document.removeEventListener("touchstart",stop),1800);
          }
        })()
    """.trimIndent()
    evaluateJavascript(script, null)
}
