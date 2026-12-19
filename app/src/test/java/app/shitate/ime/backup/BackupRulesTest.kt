package app.shitate.ime.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Android の自動バックアップの規則 (res/xml) が、ファイルのバックアップ ([Backup]) と同じものを入れているか */
class BackupRulesTest {
    /** [parent] の下の include を「domain:path」の集まりにする */
    private fun includes(parent: Element): Set<String> {
        val nodes = parent.getElementsByTagName("include")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .map { "${it.getAttribute("domain")}:${it.getAttribute("path")}" }.toSet()
    }

    private fun root(name: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/$name")).documentElement

    private val expected = listOf(Backup.LEARNING, Backup.USER_DICTIONARY, Backup.PHRASES, Backup.ROMAJI, Backup.KEYMAP)
        .map { "file:$it" }.toSet() + "sharedpref:app_settings.xml"

    @Test fun oldRulesMatchFileBackup() {
        val r = root("backup_rules.xml")
        assertEquals(expected, includes(r))
        assertEquals(0, r.getElementsByTagName("exclude").length)
    }

    @Test fun newRulesMatchFileBackup() {
        val r = root("data_extraction_rules.xml")
        for (section in listOf("cloud-backup", "device-transfer")) {
            val e = r.getElementsByTagName(section).item(0) as Element
            assertEquals(section, expected, includes(e))
        }
        val cloud = r.getElementsByTagName("cloud-backup").item(0) as Element
        assertEquals("true", cloud.getAttribute("disableIfNoEncryptionCapabilities"))
    }

    @Test fun clipHistoryIsNeverIncluded() {
        for (name in listOf("backup_rules.xml", "data_extraction_rules.xml")) {
            assertFalse(name, includes(root(name)).any { it.contains("clip_history") })
        }
    }
}
