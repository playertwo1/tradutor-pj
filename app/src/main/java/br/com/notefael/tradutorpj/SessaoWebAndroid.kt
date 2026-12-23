package br.com.notefael.tradutorpj

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsIntent

fun abrirUrlOAuthNoNavegador(activity: ComponentActivity, uri: Uri) {
    CustomTabsIntent.Builder().build().launchUrl(activity, uri)
}
