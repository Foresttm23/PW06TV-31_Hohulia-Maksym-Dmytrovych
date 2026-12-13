package com.example.mse.data.source

import java.io.File
import java.io.IOException

interface FileStore {
    fun exists(name: String): Boolean
    fun read(name: String): String
    fun write(name: String, text: String)
    fun delete(name: String)
}

// Внутрішнє сховище застосунку (filesDir): дозволи не потрібні, інші застосунки файли не бачать.
class InternalFileStore(private val dir: File) : FileStore {
    override fun exists(name: String) = File(dir, name).exists()

    override fun read(name: String): String {
        val f = File(dir, name)
        if (!f.exists()) throw java.io.FileNotFoundException("Файл $name ще не створено")
        return f.readText(Charsets.UTF_8)
    }

    // Запис через тимчасовий файл і rename: якщо процес упаде посеред запису, старий файл лишиться цілим.
    override fun write(name: String, text: String) {
        dir.mkdirs()
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        val target = File(dir, name)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) throw IOException("Не вдалося зберегти $name")
        }
    }

    override fun delete(name: String) {
        File(dir, name).delete()
    }
}
