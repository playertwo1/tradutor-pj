package br.com.notefael.tradutorpj

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SessaoWebAndroidTest {

    @Test
    fun abrirUrlOAuthNoNavegador_disparaActionViewComAUrl() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val url = "https://auth.exemplo.invalid/authorize?state=xyz"

        abrirUrlOAuthNoNavegador(activity, Uri.parse(url))

        val aberta = shadowOf(activity).nextStartedActivity
        assertNotNull(aberta)
        assertEquals(Intent.ACTION_VIEW, aberta.action)
        assertEquals(url, aberta.dataString)
    }
}
