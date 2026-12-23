package dev.aegis.remote.desktop

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.test.Test
import kotlin.test.assertEquals

class PairingQrImageTest {
    @Test
    fun displayedQrCanBeDecodedAtTypicalZoomLevels() {
        for (length in listOf(24, 40, 50, 60, 70, 80)) {
            checkQr("AEGIS3-" + "89AZ87D4tNw_xUZc9j-!".repeat(length))
        }
    }

    private fun checkQr(payload: String) {
        val image = encodeQrImage(payload)
        val pixels = IntArray(image.width * image.height)
        image.readPixels(pixels)
        for (preferred in listOf(236, 295, 354, 472)) {
            val side = qrPixelSide(image.width, preferred, preferred * 320 / 236)
            assertEquals(0, side % image.width)
            val scaled =
                IntArray(side * side) { i ->
                    val x = ((i % side + 0.5) * image.width / side).toInt()
                    val y = ((i / side + 0.5) * image.height / side).toInt()
                    pixels[y * image.width + x]
                }
            val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, scaled)))
            assertEquals(payload, QRCodeReader().decode(bitmap).text)
        }
    }
}
