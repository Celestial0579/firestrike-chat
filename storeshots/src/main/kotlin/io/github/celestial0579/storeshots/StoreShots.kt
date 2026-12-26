// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.storeshots

import app.cash.paparazzi.HtmlReportWriter
import app.cash.paparazzi.Snapshot
import app.cash.paparazzi.SnapshotHandler
import app.cash.paparazzi.SnapshotVerifier
import app.cash.paparazzi.detectMaxPercentDifferenceDefault
import java.awt.BasicStroke
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO

/** True in verify runs (verifyPaparazziDebug), where render failures must stay failures. */
fun isPaparazziVerifying(): Boolean = System.getProperty("paparazzi.test.verify")?.toBoolean() == true

/**
 * Passes every frame on to Paparazzi's own handler (HTML report, or the golden check in verify
 * runs) and writes it as an opaque 24-bit PNG (Play accepts no alpha channel) named
 * "<language>_<n>_<screen>.png" into the report directory's "store" folder.
 */
class StoreShots(
    private val language: String,
    private val expectedWidth: Int,
    private val expectedHeight: Int,
) : SnapshotHandler {
    private val delegate: SnapshotHandler =
        if (isPaparazziVerifying()) SnapshotVerifier(detectMaxPercentDifferenceDefault()) else HtmlReportWriter()
    private val dir = File(System.getProperty("paparazzi.report.dir").orEmpty(), "store")

    override fun newFrameHandler(snapshot: Snapshot, frameCount: Int, fps: Int): SnapshotHandler.FrameHandler {
        val inner = delegate.newFrameHandler(snapshot, frameCount, fps)
        // "s1_chat[de-DE]" -> "de-DE_1_chat.png"
        val screen = snapshot.testName.methodName.substringBefore('[').removePrefix("s")
        val file = File(dir, language + "_" + screen + ".png")
        return object : SnapshotHandler.FrameHandler {
            override fun handle(image: BufferedImage) {
                inner.handle(image)
                writeOpaquePng(image, file)
            }

            override fun close() = inner.close()
        }
    }

    override fun close() = delegate.close()

    private fun writeOpaquePng(image: BufferedImage, file: File) {
        val rgb = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()
        try {
            g.drawImage(image, 0, 0, null)
        } finally {
            g.dispose()
        }
        file.parentFile?.mkdirs()
        check(ImageIO.write(rgb, "png", file)) { "no PNG writer for $file" }
        if (image.width != expectedWidth || image.height != expectedHeight) {
            System.err.println(
                "store screenshot ${file.name} is ${image.width} x ${image.height} px, " +
                    "expected $expectedWidth x $expectedHeight",
            )
        }
    }
}

/** A small made-up whiteboard photo (sticky notes and arrows) as base64 PNG. */
fun whiteboardPng(): String {
    val size = 240
    val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    try {
        g.color = Color(0xEEEEE8)
        g.fillRect(0, 0, size, size)
        val notes = listOf(Color(0xF7D85C), Color(0xF2A0B5), Color(0x8CC8F0), Color(0xA8DC8C))
        notes.forEachIndexed { i, color ->
            g.color = color
            g.fillRect(20 + (i % 2) * 110, 24 + (i / 2) * 104, 86, 72)
            g.color = Color(0x55555A)
            g.fillRect(30 + (i % 2) * 110, 40 + (i / 2) * 104, 60, 5)
            g.fillRect(30 + (i % 2) * 110, 54 + (i / 2) * 104, 44, 5)
        }
        g.color = Color(0x2E5AAC)
        g.stroke = BasicStroke(4f)
        g.drawLine(108, 60, 128, 60)
        g.drawLine(63, 98, 63, 126)
        g.drawLine(173, 98, 173, 126)
    } finally {
        g.dispose()
    }
    val out = ByteArrayOutputStream()
    check(ImageIO.write(image, "png", out)) { "no PNG writer" }
    return Base64.getEncoder().encodeToString(out.toByteArray())
}
