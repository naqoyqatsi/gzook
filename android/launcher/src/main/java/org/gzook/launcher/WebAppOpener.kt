package org.gzook.launcher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.customtabs.CustomTabsSession
import androidx.browser.trusted.TrustedWebActivityIntentBuilder

/**
 * Opens gzook's web apps full screen. A web app the browser installed on the phone (a WebAPK) opens
 * by itself. Otherwise the app opens as a Trusted Web Activity: the browser shows the page without its
 * address bar if the site's `/.well-known/assetlinks.json` names the launcher and its signing key, and
 * as a Custom Tab with the address otherwise. A browser without Custom Tabs opens an ordinary page.
 *
 * The connection to the browser stays open, because the browser checks the site for as long as the
 * session lives.
 */
class WebAppOpener(private val context: Context) {
    private var browser: String? = null
    private var session: CustomTabsSession? = null
    private var connection: CustomTabsServiceConnection? = null

    /** Opens [url] in the browser [browser] names. */
    fun open(url: String, browser: String) {
        val uri = Uri.parse(url)
        installedApp(uri)?.let { app ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).setComponent(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
        val ready = session
        if (ready != null && this.browser == browser) {
            launch(uri, ready, browser)
            return
        }
        disconnect()
        val connection = object : CustomTabsServiceConnection() {
            override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
                client.warmup(0)
                val session = client.newSession(null)
                this@WebAppOpener.session = session
                if (session == null) page(uri, browser) else launch(uri, session, browser)
            }

            override fun onServiceDisconnected(name: ComponentName) {
                session = null
            }
        }
        val bound = try {
            CustomTabsClient.bindCustomTabsService(context, browser, connection)
        } catch (e: SecurityException) {
            Log.w(TAG, "Can't connect to $browser: ${e.message}")
            false
        }
        if (bound) {
            this.browser = browser
            this.connection = connection
        } else {
            page(uri, browser)
        }
    }

    /**
     * An app that opens [uri] but not every web page, such as the web app installed from it. Browsers
     * open every page.
     */
    private fun installedApp(uri: Uri): ComponentName? {
        val packages = context.packageManager
        fun handlers(page: Uri) = packages.queryIntentActivities(Intent(Intent.ACTION_VIEW, page).addCategory(Intent.CATEGORY_BROWSABLE), 0)
            .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        val browsers = handlers(Uri.parse("https://example.com/")).map { it.packageName }.toSet()
        return handlers(uri).firstOrNull { it.packageName !in browsers && it.packageName != context.packageName }
    }

    private fun launch(uri: Uri, session: CustomTabsSession, browser: String) {
        val intent = TrustedWebActivityIntentBuilder(uri).build(session).intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            page(uri, browser)
        }
    }

    private fun page(uri: Uri, browser: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(browser).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }

    private fun disconnect() {
        connection?.let { runCatching { context.unbindService(it) } }
        connection = null
        session = null
        browser = null
    }

    private companion object {
        const val TAG = "gzook.launcher"
    }
}
