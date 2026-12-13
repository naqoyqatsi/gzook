package org.gzook.child.launcher

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.Xml
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import org.xmlpull.v1.XmlPullParser

/** An installed icon pack, made for launchers like Nova or ADW. */
data class IconPack(val packageName: String, val label: String)

/** Finds the installed icon packs and reads the one the child chose. */
class IconPacks(private val context: Context) {
    private val packageManager = context.packageManager
    private var cached: PackIcons? = null

    /** The installed icon packs, by name. */
    fun installed(): List<IconPack> =
        ACTIONS.flatMap { packageManager.queryIntentActivities(Intent(it), 0) }
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map { IconPack(it.packageName, it.loadLabel(packageManager).toString()) }
            .sortedBy { it.label.lowercase() }

    /** The pictures of the pack [packageName], or null if it is not installed or can't be read. */
    @Synchronized
    fun icons(packageName: String): PackIcons? {
        cached?.takeIf { it.packageName == packageName }?.let { return it }
        val icons = try {
            val resources = packageManager.getResourcesForApplication(packageName)
            PackIcons(packageName, resources, readAppfilter(resources, packageName) ?: return null)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        } catch (e: Exception) {
            Log.w(TAG, "Can't read the icon pack $packageName", e)
            return null
        }
        cached = icons
        return icons
    }

    /** Drops what was read from [packageName], so that an updated pack is read again. */
    @Synchronized
    fun forget(packageName: String) {
        if (cached?.packageName == packageName) cached = null
    }

    /** Packs keep their appfilter as an XML resource, or as a file in their assets. */
    @SuppressLint("DiscouragedApi")
    private fun readAppfilter(resources: Resources, packageName: String): Appfilter? {
        val id = resources.getIdentifier("appfilter", "xml", packageName)
        if (id != 0) {
            val parser = resources.getXml(id)
            try {
                return parseAppfilter(parser)
            } finally {
                parser.close()
            }
        }
        return try {
            resources.assets.open("appfilter.xml").use { stream ->
                parseAppfilter(Xml.newPullParser().apply { setInput(stream, null) })
            }
        } catch (_: java.io.IOException) {
            null
        }
    }

    private companion object {
        const val TAG = "gzook.iconpacks"

        /** The intents icon packs answer to, one for each launcher family. */
        val ACTIONS = listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.teslacoilsw.launcher.THEME",
            "com.gau.go.launcherex.theme",
            "com.anddoes.launcher.THEME",
            "com.fede.launcher.THEME_ICONPACK",
        )
    }
}

/**
 * An icon pack's pictures. An app the pack knows gets its own picture. Any other app gets its
 * usual icon, shrunk onto one of the pack's backgrounds and cut by its mask, when the pack has them.
 */
class PackIcons internal constructor(val packageName: String, private val resources: Resources, private val appfilter: Appfilter) {
    fun icon(component: ComponentName, original: Drawable, density: Int, px: Int): Bitmap {
        appfilter.drawables[componentKey(component.packageName, component.className)]
            ?.let { drawable(it, density) }
            ?.let { return it.toBitmap(px, px) }
        if (appfilter.backs.isEmpty() && appfilter.mask == null && appfilter.upon == null) return original.toBitmap(px, px)

        val bitmap = createBitmap(px, px)
        val canvas = Canvas(bitmap)
        appfilter.backs.takeIf { it.isNotEmpty() }
            ?.let { drawable(it[Math.floorMod(component.hashCode(), it.size)], density) }
            ?.let { it.setBounds(0, 0, px, px); it.draw(canvas) }

        val app = createBitmap(px, px)
        val appCanvas = Canvas(app)
        val inner = (px * appfilter.scale).toInt()
        val offset = (px - inner) / 2
        original.setBounds(offset, offset, offset + inner, offset + inner)
        original.draw(appCanvas)
        appfilter.mask?.let { drawable(it, density) }?.let { mask ->
            appCanvas.drawBitmap(mask.toBitmap(px, px), 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
        }
        canvas.drawBitmap(app, 0f, 0f, null)

        appfilter.upon?.let { drawable(it, density) }?.let { it.setBounds(0, 0, px, px); it.draw(canvas) }
        return bitmap
    }

    @SuppressLint("DiscouragedApi")
    private fun drawable(name: String, density: Int): Drawable? {
        val id = resources.getIdentifier(name, "drawable", packageName).takeIf { it != 0 }
            ?: resources.getIdentifier(name, "mipmap", packageName).takeIf { it != 0 }
            ?: return null
        return try {
            resources.getDrawableForDensity(id, density, null)
        } catch (_: Resources.NotFoundException) {
            null
        }
    }
}

/** What an icon pack's appfilter.xml says: a picture for each app, and how to dress the others. */
data class Appfilter(
    /** Picture names by [componentKey]. */
    val drawables: Map<String, String>,
    val backs: List<String>,
    val mask: String?,
    val upon: String?,
    val scale: Float,
)

fun parseAppfilter(parser: XmlPullParser): Appfilter {
    val drawables = HashMap<String, String>()
    val backs = mutableListOf<String>()
    var mask: String? = null
    var upon: String? = null
    var scale = 1f
    fun images() = (0 until parser.attributeCount)
        .filter { parser.getAttributeName(it).startsWith("img") }
        .mapNotNull { parser.getAttributeValue(it).takeIf(String::isNotEmpty) }

    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType != XmlPullParser.START_TAG) continue
        when (parser.name) {
            "item" -> {
                val key = parser.getAttributeValue(null, "component")?.let(::parseComponent)
                val drawable = parser.getAttributeValue(null, "drawable")
                if (key != null && !drawable.isNullOrEmpty()) drawables.putIfAbsent(key, drawable)
            }
            "iconback" -> backs += images()
            "iconmask" -> mask = images().firstOrNull()
            "iconupon" -> upon = images().firstOrNull()
            "scale" -> scale = parser.getAttributeValue(null, "factor")?.toFloatOrNull()?.takeIf { it > 0f && it <= 1f } ?: 1f
        }
    }
    return Appfilter(drawables, backs, mask, upon, scale)
}

/** Turns `ComponentInfo{org.example/.Main}` into the [componentKey] `org.example/org.example.Main`. */
fun parseComponent(value: String): String? {
    val inner = value.trim().removePrefix("ComponentInfo{").removeSuffix("}")
    val slash = inner.indexOf('/')
    if (slash <= 0 || slash == inner.lastIndex) return null
    val packageName = inner.substring(0, slash)
    val className = inner.substring(slash + 1)
    return componentKey(packageName, if (className.startsWith('.')) packageName + className else className)
}

fun componentKey(packageName: String, className: String): String = "$packageName/$className"
