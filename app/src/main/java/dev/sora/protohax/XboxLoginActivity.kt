package dev.sora.protohax

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import java.io.File

/**
 * Microsoft sign-in. Opens the login page and catches the authorization code from the redirect.
 */
class XboxLoginActivity : Activity() {

	private var done = false

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)

		// always start from a clean session so the user can switch accounts
		CookieManager.getInstance().removeAllCookies(null)

		val webView = WebView(this)
		webView.settings.javaScriptEnabled = true
		webView.settings.domStorageEnabled = true
		webView.webViewClient = object : WebViewClient() {
			override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
				return handleUrl(request.url.toString())
			}

			override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
				handleUrl(url)
			}
		}
		setContentView(webView)
		webView.loadUrl(LOGIN_URL)
	}

	private fun handleUrl(url: String): Boolean {
		if (done || !url.startsWith(REDIRECT_URL)) return false
		val code = Uri.parse(url).getQueryParameter("code")
		if (code.isNullOrEmpty()) {
			return false
		}
		done = true
		File(filesDir, RelayService.TOKEN_FILE).writeText(code)
		Toast.makeText(this, "Вход выполнен", Toast.LENGTH_SHORT).show()
		setResult(RESULT_OK)
		finish()
		return true
	}

	companion object {
		private const val REDIRECT_URL = "https://login.live.com/oauth20_desktop.srf"
		private const val LOGIN_URL = "https://login.live.com/oauth20_authorize.srf?client_id=00000000441cc96b" +
			"&redirect_uri=$REDIRECT_URL&response_type=code&scope=service::user.auth.xboxlive.com::MBI_SSL"
	}
}
