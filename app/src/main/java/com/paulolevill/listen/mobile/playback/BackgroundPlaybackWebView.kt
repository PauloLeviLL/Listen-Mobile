package com.paulolevill.listen.mobile.playback

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView

/**
 * WebView host de reprodução em segundo plano.
 *
 * O Chromium/WebView pausa o conteúdo quando a janela fica invisível. Durante uma
 * sessão ativa do player do YouTube repassamos [View.VISIBLE] ao delegate nativo
 * para manter o renderer e o áudio ativos, sem alterar a visibilidade real da view
 * na hierarquia do Compose.
 */
internal class BackgroundPlaybackWebView(context: Context) : WebView(context.applicationContext) {

    /** Retorna true enquanto o player deve continuar ativo mesmo sem janela visível. */
    var shouldKeepActive: (() -> Boolean)? = null

    private fun keepActive(): Boolean = shouldKeepActive?.invoke() == true

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (keepActive()) View.VISIBLE else visibility)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, if (keepActive()) View.VISIBLE else visibility)
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(if (keepActive()) View.VISIBLE else visibility)
    }

    override fun onPause() {
        if (keepActive()) return
        super.onPause()
    }
}

/**
 * Mantém uma única WebView viva no escopo do processo/aplicação. A view é criada
 * com o `applicationContext`, portanto não retém a Activity; quando o Compose não
 * a exibe, ela permanece apenas no pool e é reanexada pelo `AndroidView` depois.
 */
internal object YouTubeEmbedWebViewPool {

    private var pooledView: BackgroundPlaybackWebView? = null

    fun acquire(context: Context): BackgroundPlaybackWebView {
        val appContext = context.applicationContext
        val existing = pooledView
        if (existing != null) {
            (existing.parent as? ViewGroup)?.removeView(existing)
            return existing
        }
        return BackgroundPlaybackWebView(appContext).also { pooledView = it }
    }

    fun release(view: BackgroundPlaybackWebView) {
        view.shouldKeepActive = null
        (view.parent as? ViewGroup)?.removeView(view)
        if (pooledView === view) return
        view.destroy()
    }
}
