package com.jhonier.opticacamera

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Óptica", appName)
  }

  @Test
  fun `apply custom filter transforms bitmap without errors`() {
    val src = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
    src.eraseColor(android.graphics.Color.rgb(120, 140, 160))
    val filtered = com.jhonier.opticacamera.camera.ImageFilterRenderer.applyFilterToBitmap(
      src,
      com.jhonier.opticacamera.model.BuiltInFilters.CINE_AMBAR
    )
    assertEquals(16, filtered.width)
    assertEquals(16, filtered.height)
    filtered.recycle()
    src.recycle()
  }
}
