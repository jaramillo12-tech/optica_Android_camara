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

  @Test
  fun `dirty flash brightens center more than corners and preserves dimensions`() {
    val size = 64
    val src = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    src.eraseColor(android.graphics.Color.rgb(110, 110, 110))

    val filtered = com.jhonier.opticacamera.camera.ImageFilterRenderer.applyFilterToBitmap(
      src,
      com.jhonier.opticacamera.model.BuiltInFilters.DIRTY_FLASH
    )
    assertEquals(size, filtered.width)
    assertEquals(size, filtered.height)

    val centerPixel = filtered.getPixel(size / 2, (size * 0.46f).toInt())
    val cornerPixel = filtered.getPixel(1, 1)
    val centerLuma = android.graphics.Color.red(centerPixel) +
      android.graphics.Color.green(centerPixel) +
      android.graphics.Color.blue(centerPixel)
    val cornerLuma = android.graphics.Color.red(cornerPixel) +
      android.graphics.Color.green(cornerPixel) +
      android.graphics.Color.blue(cornerPixel)

    assert(centerLuma > cornerLuma) {
      "Expected Dirty Flash center ($centerLuma) to be brighter than corner ($cornerLuma)"
    }
    filtered.recycle()
    src.recycle()
  }

  @Test
  fun `fade lifts blacks and vignette darkens corners consistently`() {
    val size = 64
    val blackSrc = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    blackSrc.eraseColor(android.graphics.Color.BLACK)

    val fadeOnly = com.jhonier.opticacamera.model.FilterConfig(
      id = "fade_test",
      name = "Fade",
      fade = 0.6f,
    )
    val faded = com.jhonier.opticacamera.camera.ImageFilterRenderer.applyFilterToBitmap(blackSrc, fadeOnly)
    val centerFade = faded.getPixel(size / 2, size / 2)
    assert(android.graphics.Color.red(centerFade) >= 40) {
      "Expected fade to lift pure black to >=40, got ${android.graphics.Color.red(centerFade)}"
    }
    faded.recycle()
    blackSrc.recycle()

    val midSrc = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    midSrc.eraseColor(android.graphics.Color.rgb(160, 160, 160))
    val vigAndGrain = com.jhonier.opticacamera.model.FilterConfig(
      id = "vig_grain_test",
      name = "VigGrain",
      vignette = 0.75f,
      grain = 0.40f,
    )
    val result = com.jhonier.opticacamera.camera.ImageFilterRenderer.applyFilterToBitmap(midSrc, vigAndGrain)
    assertEquals(size, result.width)
    assertEquals(size, result.height)
    val centerLuma = android.graphics.Color.red(result.getPixel(size / 2, size / 2))
    val cornerLuma = android.graphics.Color.red(result.getPixel(0, 0))
    assert(centerLuma > cornerLuma) {
      "Expected vignette center ($centerLuma) to stay brighter than corner ($cornerLuma)"
    }
    result.recycle()
    midSrc.recycle()
  }
}
