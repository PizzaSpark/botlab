package dev.botlab.loader

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipInputStream
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory

/**
 * One loaded copy of the runtime and bots. Classes are read into memory first, so their files are
 * never locked, and dropping the loader drops the old code.
 */
class Generation(private val classes: Map<String, ByteArray>, parent: ClassLoader) : ClassLoader("botlab", parent) {
    val names: Set<String> get() = classes.keys

    override fun findClass(name: String): Class<*> {
        val bytes = classes[name] ?: throw ClassNotFoundException(name)
        return defineClass(name, bytes, 0, bytes.size)
    }

    companion object {
        /** Reads .class files from a folder, and from any jars directly inside it. */
        fun readFolder(folder: Path, into: MutableMap<String, ByteArray>) {
            if (!folder.isDirectory()) return
            Files.walk(folder).use { files ->
                for (file in files) {
                    when (file.extension) {
                        "class" -> into[className(folder.relativize(file).invariantSeparatorsPathString)] = Files.readAllBytes(file)
                        "jar" -> if (file.parent == folder) readZip(Files.newInputStream(file), into)
                    }
                }
            }
        }

        fun readZip(stream: InputStream, into: MutableMap<String, ByteArray>) {
            ZipInputStream(stream).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name.endsWith(".class")) into[className(entry.name)] = zip.readBytes()
                }
            }
        }

        private fun className(path: String) = path.removeSuffix(".class").replace('/', '.')
    }
}
