package com.mediguard.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class AllScreensNavigationAuditTest {

    private fun findXmlFile(relativePath: String): File {
        val file1 = File(relativePath)
        if (file1.exists()) return file1
        val file2 = File("app/$relativePath")
        if (file2.exists()) return file2
        throw AssertionError("Cannot find file at $relativePath or app/$relativePath")
    }

    @Test
    fun testAllNavGraphDestinationsAndActionsIntegrity() {
        val navGraphFile = findXmlFile("src/main/res/navigation/nav_graph.xml")
        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()
        val doc = builder.parse(navGraphFile)

        val destinationNodes = doc.getElementsByTagName("fragment")
        val destinationIds = mutableSetOf<String>()
        val fragmentClassNames = mutableListOf<String>()

        for (i in 0 until destinationNodes.length) {
            val node = destinationNodes.item(i)
            val attrs = node.attributes
            val idAttr = attrs.getNamedItem("android:id")?.nodeValue
            val nameAttr = attrs.getNamedItem("android:name")?.nodeValue

            assertNotNull("Each fragment destination must have android:id", idAttr)
            val cleanId = idAttr!!.substringAfter("@+id/").substringAfter("@id/")
            destinationIds.add(cleanId)

            if (nameAttr != null) {
                fragmentClassNames.add(nameAttr)
            }
        }

        // Verify there are at least 20 screens/destinations configured
        assertTrue("Nav graph must define all screens (found ${destinationIds.size})", destinationIds.size >= 20)

        // Verify all fragment classes exist and can be loaded by ClassLoader
        for (className in fragmentClassNames) {
            val clazz = try {
                Class.forName(className)
            } catch (e: ClassNotFoundException) {
                null
            }
            assertNotNull("Fragment class must exist and compile: $className", clazz)
        }

        // Verify every action points to a real, valid destination
        val actionNodes = doc.getElementsByTagName("action")
        for (i in 0 until actionNodes.length) {
            val node = actionNodes.item(i)
            val attrs = node.attributes
            val actionId = attrs.getNamedItem("android:id")?.nodeValue?.substringAfter("@+id/")?.substringAfter("@id/")
            val destAttr = attrs.getNamedItem("app:destination")?.nodeValue

            assertNotNull("Action must define app:destination: $actionId", destAttr)
            val targetDestId = destAttr!!.substringAfter("@+id/").substringAfter("@id/")
            assertTrue(
                "Action $actionId targets invalid destination: $targetDestId",
                destinationIds.contains(targetDestId)
            )
        }
    }

    @Test
    fun testPatientBottomNavigationMenuMatchesNavGraph() {
        val navGraphFile = findXmlFile("src/main/res/navigation/nav_graph.xml")
        val bottomNavFile = findXmlFile("src/main/res/menu/bottom_nav_menu.xml")

        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()

        val navDoc = builder.parse(navGraphFile)
        val fragmentNodes = navDoc.getElementsByTagName("fragment")
        val navDestinationIds = mutableSetOf<String>()
        for (i in 0 until fragmentNodes.length) {
            val id = fragmentNodes.item(i).attributes.getNamedItem("android:id")?.nodeValue
                ?.substringAfter("@+id/")?.substringAfter("@id/")
            if (id != null) navDestinationIds.add(id)
        }

        val menuDoc = builder.parse(bottomNavFile)
        val menuItems = menuDoc.getElementsByTagName("item")
        assertEquals("Patient bottom navigation should have 5 core tabs", 5, menuItems.length)

        val expectedTabs = setOf("nav_home", "nav_medicines", "nav_history", "nav_talk", "nav_more")
        val actualTabs = mutableSetOf<String>()

        for (i in 0 until menuItems.length) {
            val item = menuItems.item(i)
            val id = item.attributes.getNamedItem("android:id")?.nodeValue
                ?.substringAfter("@+id/")?.substringAfter("@id/")
            assertNotNull("Bottom nav item must have an id", id)
            actualTabs.add(id!!)
            assertTrue(
                "Bottom nav tab '$id' must match a top-level destination in nav_graph.xml",
                navDestinationIds.contains(id)
            )
        }

        assertEquals(expectedTabs, actualTabs)
    }

    @Test
    fun testAdminBottomNavigationMenuMatchesNavGraph() {
        val navGraphFile = findXmlFile("src/main/res/navigation/nav_graph.xml")
        val adminMenuFile = findXmlFile("src/main/res/menu/menu_admin_bottom_nav.xml")

        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()

        val navDoc = builder.parse(navGraphFile)
        val fragmentNodes = navDoc.getElementsByTagName("fragment")
        val navDestinationIds = mutableSetOf<String>()
        for (i in 0 until fragmentNodes.length) {
            val id = fragmentNodes.item(i).attributes.getNamedItem("android:id")?.nodeValue
                ?.substringAfter("@+id/")?.substringAfter("@id/")
            if (id != null) navDestinationIds.add(id)
        }

        val menuDoc = builder.parse(adminMenuFile)
        val menuItems = menuDoc.getElementsByTagName("item")
        assertEquals("Admin bottom navigation should have 5 items", 5, menuItems.length)

        for (i in 0 until menuItems.length) {
            val item = menuItems.item(i)
            val id = item.attributes.getNamedItem("android:id")?.nodeValue
                ?.substringAfter("@+id/")?.substringAfter("@id/")
            assertNotNull("Admin menu item must have an id", id)
            if (id != "nav_admin_more") {
                assertTrue(
                    "Admin menu item '$id' must exist in nav_graph.xml",
                    navDestinationIds.contains(id)
                )
            }
        }
    }
}
