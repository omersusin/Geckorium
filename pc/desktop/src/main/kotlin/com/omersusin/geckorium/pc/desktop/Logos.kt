package com.omersusin.geckorium.pc.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omersusin.geckorium.pc.KnownBrowser
import com.omersusin.geckorium.pc.Launcher
import com.omersusin.geckorium.pc.Os
import com.omersusin.geckorium.pc.PcBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import javax.swing.filechooser.FileSystemView

/**
 * Icons of the browsers that are installed here. Geckorium does not contain any
 * logo: the real icon comes from the program itself, and a letter stands in for it.
 */
class Logos(private val launcher: Launcher, private val os: Os) {

    private val cache = ConcurrentHashMap<String, java.util.Optional<ImageBitmap>>()

    fun of(browser: PcBrowser): ImageBitmap? = cache.getOrPut(browser.id) { java.util.Optional.ofNullable(load(browser)) }.orElse(null)

    private fun load(browser: PcBrowser): ImageBitmap? = try {
        when (os) {
            Os.LINUX -> linux(browser)
            else -> launcher.command(browser.profiles.first())?.first()?.let(::File)?.let { program ->
                // On macOS the icon belongs to the folder "Name.app" and not to the program inside.
                system(generateSequence(program) { it.parentFile }.firstOrNull { it.name.endsWith(".app") } ?: program)
            }
        }?.toComposeImageBitmap()
    } catch (_: Exception) {
        // Broken icon files happen. The letter is good enough.
        null
    }

    private fun system(file: File): BufferedImage? {
        val icon = FileSystemView.getFileSystemView().getSystemIcon(file, SIZE, SIZE) ?: return null
        val image = BufferedImage(icon.iconWidth, icon.iconHeight, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        icon.paintIcon(null, g, 0, 0)
        g.dispose()
        return image
    }

    private fun linux(browser: PcBrowser): BufferedImage? {
        val app = if (browser.packaging == "Flatpak") browser.root.path.substringAfter("/.var/app/", "").substringBefore('/') else ""
        val names = (listOf(app) + browser.known?.programs.orEmpty() + browser.id).filter { it.isNotEmpty() && ' ' !in it }.map { it.removeSuffix("-stable") }.distinct()
        val home = System.getProperty("user.home")
        val themes = listOf("$home/.local/share", "/var/lib/flatpak/exports/share", "$home/.local/share/flatpak/exports/share", "/usr/local/share", "/usr/share")
        val files = names.flatMap { name ->
            listOf(256, 128, 512, 96, 64, 48).flatMap { size -> themes.map { File("$it/icons/hicolor/${size}x$size/apps/$name.png") } } +
                File("/usr/share/pixmaps/$name.png") + File("/snap/$name/current/meta/gui/icon.png") +
                listOf("/usr/lib/$name", "/usr/lib64/$name", "/opt/$name").map { File("$it/browser/chrome/icons/default/default128.png") }
        }
        return files.firstOrNull { it.isFile }?.let(ImageIO::read)
    }

    private companion object {
        const val SIZE = 128
    }
}

@Composable
fun Logo(logos: Logos, browser: PcBrowser, size: Dp) {
    val image by produceState<ImageBitmap?>(null, browser.id) { value = withContext(Dispatchers.IO) { logos.of(browser) } }
    val found = image
    if (found != null) Image(found, null, Modifier.size(size), filterQuality = FilterQuality.High) else Letter(browser.label, size)
}

/** For a browser without an icon, for example one on another device. */
@Composable
fun Letter(name: String, size: Dp, symbol: String? = null) {
    val look = LocalLook.current
    Box(Modifier.size(size).background(look.sunken, RoundedCornerShape(size / 4)), Alignment.Center) {
        if (symbol != null) Symbol(symbol, look.ink2, size / 2)
        else Words(name.take(1).uppercase(), if (size > 32.dp) Type.name else Type.small, look.ink2)
    }
}

/** "Brave" from a phone gets the icon of the Brave that is installed here, if there is one. */
fun sameBrowser(label: String, all: List<PcBrowser>): PcBrowser? {
    val row = KnownBrowser.entries.firstOrNull { it.label.equals(label, true) }
    return all.firstOrNull { it.label.equals(label, true) || row != null && it.known == row }
}
