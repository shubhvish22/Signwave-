package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.SignDictionaryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read app name and offline sign dictionary from assets`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("SignWave", appName)

    val repo = SignDictionaryRepository.loadFromAssets(context)
    assertTrue(repo.getAll().size >= 20)
    assertNotNull(repo.getById("sign_thank_you"))
    assertNotNull(repo.getById("sign_help"))
    assertNotNull(repo.getById("sign_water"))
  }
}
