package com.sarim.studio.media

import android.graphics.ImageFormat
import android.media.Image

/** Converts ARGB pixels to 8-bit 4:2:0 YUV for Android H.264 encoders. */
object Yuv420Converter {
    enum class Layout { PLANAR, SEMI_PLANAR }
    enum class Standard { BT601, BT709 }

    fun convert(argb: IntArray, width: Int, height: Int, layout: Layout, standard: Standard = Standard.BT601): ByteArray {
        require(width > 0 && height > 0 && width <= Int.MAX_VALUE / height && width % 2 == 0 && height % 2 == 0) {
            "YUV420 width and height must be positive, even and safe"
        }
        val ySize = width * height
        val output = ByteArray(ySize + ySize / 2)
        convertInto(argb, width, height, layout, output, standard)
        return output
    }

    /** Copies planar Y/U/V bytes into an Image acquired from a flexible YUV420 codec input. */
    fun writePlanarToImage(planar: ByteArray, width: Int, height: Int, image: Image) {
        require(image.format == ImageFormat.YUV_420_888) { "Codec input image is not YUV_420_888" }
        require(width > 0 && height > 0 && width % 2 == 0 && height % 2 == 0)
        val ySize = width * height
        val chromaSize = ySize / 4
        require(planar.size == ySize + chromaSize * 2)
        val planes = image.planes
        require(planes.size == 3)
        copyPlane(planar, 0, width, height, planes[0].buffer, planes[0].rowStride, planes[0].pixelStride)
        copyPlane(planar, ySize, width / 2, height / 2, planes[1].buffer, planes[1].rowStride, planes[1].pixelStride)
        copyPlane(planar, ySize + chromaSize, width / 2, height / 2, planes[2].buffer, planes[2].rowStride, planes[2].pixelStride)
    }

    private fun copyPlane(
        source: ByteArray,
        sourceOffset: Int,
        width: Int,
        height: Int,
        destination: java.nio.ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
    ) {
        val base = destination.position()
        for (row in 0 until height) {
            for (column in 0 until width) {
                val index = base + row * rowStride + column * pixelStride
                require(index < destination.limit()) { "Codec input image plane buffer is too small" }
                destination.put(index, source[sourceOffset + row * width + column])
            }
        }
    }

    fun convertInto(
        argb: IntArray,
        width: Int,
        height: Int,
        layout: Layout,
        output: ByteArray,
        standard: Standard = Standard.BT601,
    ) {
        require(width > 0 && height > 0 && width <= Int.MAX_VALUE / height && width % 2 == 0 && height % 2 == 0) { "YUV420 width and height must be positive, even and safe" }
        require(argb.size == width * height)
        val ySize = width * height
        val chromaSize = ySize / 4
        require(output.size == ySize + chromaSize * 2) { "Output buffer must have exactly 1.5 bytes per pixel" }
        output.fill(0)
        var chromaIndex = ySize
        for (row in 0 until height) {
            for (column in 0 until width) {
                val pixel = argb[row * width + column]
                val red = (pixel shr 16) and 0xff
                val green = (pixel shr 8) and 0xff
                val blue = pixel and 0xff
                val y = if (standard == Standard.BT709)
                    ((47 * red + 157 * green + 16 * blue + 128) shr 8) + 16
                else ((66 * red + 129 * green + 25 * blue + 128) shr 8) + 16
                output[row * width + column] = y.coerceIn(0, 255).toByte()
                if (row % 2 == 0 && column % 2 == 0) {
                    val p1 = argb[row * width + column]
                    val p2 = argb[row * width + column + 1]
                    val p3 = argb[(row + 1) * width + column]
                    val p4 = argb[(row + 1) * width + column + 1]
                    val r = (((p1 shr 16) and 0xff) + ((p2 shr 16) and 0xff) +
                        ((p3 shr 16) and 0xff) + ((p4 shr 16) and 0xff)) / 4
                    val g = (((p1 shr 8) and 0xff) + ((p2 shr 8) and 0xff) +
                        ((p3 shr 8) and 0xff) + ((p4 shr 8) and 0xff)) / 4
                    val b = ((p1 and 0xff) + (p2 and 0xff) + (p3 and 0xff) + (p4 and 0xff)) / 4
                    val u = if (standard == Standard.BT709)
                        ((-26 * r - 87 * g + 112 * b + 128) shr 8) + 128
                    else ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = if (standard == Standard.BT709)
                        ((112 * r - 102 * g - 10 * b + 128) shr 8) + 128
                    else ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    if (layout == Layout.PLANAR) {
                        output[chromaIndex] = u.coerceIn(0, 255).toByte()
                        output[chromaIndex + chromaSize] = v.coerceIn(0, 255).toByte()
                        chromaIndex++
                    } else {
                        output[chromaIndex++] = u.coerceIn(0, 255).toByte()
                        output[chromaIndex++] = v.coerceIn(0, 255).toByte()
                    }
                }
            }
        }
    }
}
