package io.quarantaine

import io.quarantaine.gfx.Tex
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Les textures photo préparées (tools/bake_textures.py) sont présentes, lisibles et en 512x512. */
class TexturesTest {
    @Test
    fun bakedTexturesArePackaged() {
        for (name in Tex.NAMES.filterNotNull()) {
            for (suffix in listOf("_d", "_n")) {
                val stream = Tex::class.java.getResourceAsStream("/tex/$name$suffix.jpg")
                assertNotNull(stream, "texture manquante : $name$suffix")
                val img = stream.use { ImageIO.read(it) }
                assertNotNull(img, "texture illisible : $name$suffix")
                assertEquals(512, img.width, "$name$suffix")
                assertEquals(512, img.height, "$name$suffix")
            }
        }
    }
}
