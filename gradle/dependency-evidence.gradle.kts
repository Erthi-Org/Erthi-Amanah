import groovy.json.JsonOutput
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import org.w3c.dom.Element
import java.io.File
import java.security.MessageDigest
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

val evidenceDir = layout.buildDirectory.dir("reports/dependency-evidence")

tasks.register("writeDebugDependencyEvidence") {
    group = "verification"
    description = "Inventory resolved Debug runtime components, artifact checksums and declared licenses."
    outputs.dir(evidenceDir)
    // Resolution metadata and upstream POM availability are part of each report.
    outputs.upToDateWhen { false }

    doLast {
        val configuration = project.configurations.getByName("debugRuntimeClasspath")
        val resolution = configuration.incoming.resolutionResult
        val modules = resolution.allComponents.mapNotNull { it.id as? ModuleComponentIdentifier }
            .sortedBy { it.displayName }
        check(modules.isNotEmpty()) { "Debug runtime dependency graph is empty" }

        val pomResults = project.dependencies.createArtifactResolutionQuery()
            .forComponents(modules)
            .withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java)
            .execute()
        val poms = pomResults.resolvedComponents.associate { component ->
            component.id to component.getArtifacts(MavenPomArtifact::class.java)
                .filterIsInstance<ResolvedArtifactResult>().singleOrNull()?.file
        }
        val artifacts = configuration.incoming.artifacts.artifacts.groupBy { it.id.componentIdentifier }

        val xml = DocumentBuilderFactory.newDefaultInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "")
            setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "")
        }.newDocumentBuilder()

        fun licenses(pom: File): List<Map<String, String>> {
            val root = xml.parse(pom).documentElement
            val declared = root.childNodes.elements().singleOrNull { it.tagName == "licenses" }
            return declared?.childNodes?.elements().orEmpty().filter { it.tagName == "license" }.mapNotNull { entry ->
                val name = entry.childNodes.elements().firstOrNull { it.tagName == "name" }
                    ?.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val url = entry.childNodes.elements().firstOrNull { it.tagName == "url" }
                    ?.textContent?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                if (url == null) mapOf("name" to name) else mapOf("name" to name, "url" to url)
            }
        }

        fun reference(id: ModuleComponentIdentifier): String =
            "pkg:maven/${id.group}/${id.module}@${id.version}"

        val inventory = modules.map { id ->
            val pom = poms[id]
            val declared = pom?.let { runCatching { licenses(it) } }
            val licenseList = declared?.getOrNull().orEmpty()
            val licenseStatus = when {
                pom == null -> "pom_unavailable"
                declared?.isFailure == true -> "pom_unreadable"
                licenseList.isEmpty() -> "no_direct_license_declaration"
                else -> "declared_in_pom"
            }
            val files = artifacts[id].orEmpty().map { artifact ->
                mapOf("name" to artifact.file.name, "sha256" to artifact.file.sha256())
            }.sortedBy { it.getValue("name") }
            mapOf(
                "coordinate" to id.displayName,
                "purl" to reference(id),
                "licenseStatus" to licenseStatus,
                "licenses" to licenseList,
                "artifacts" to files,
            )
        }

        val rootRef = "com.erthi.amanah.debug"
        val edges = resolution.allComponents.mapNotNull { component ->
            val from = when (val id = component.id) {
                is ModuleComponentIdentifier -> reference(id)
                resolution.root.id -> rootRef
                else -> return@mapNotNull null
            }
            val targets = component.dependencies.filterIsInstance<ResolvedDependencyResult>()
                .filterNot { it.isConstraint }
                .mapNotNull { it.selected.id as? ModuleComponentIdentifier }
                .map(::reference).distinct().sorted()
            mapOf("ref" to from, "dependsOn" to targets)
        }.sortedBy { it["ref"].toString() }
        val components = modules.zip(inventory).map { (id, entry) ->
            val purl = reference(id)
            val component = linkedMapOf<String, Any>(
                "type" to "library", "bom-ref" to purl, "purl" to purl,
                "group" to id.group, "name" to id.module, "version" to id.version,
            )
            val declared = entry.getValue("licenses") as List<*>
            if (declared.isNotEmpty()) component["licenses"] = declared.map { mapOf("license" to it) }
            component
        }

        val output = evidenceDir.get().asFile.apply { mkdirs() }
        fun writeJson(name: String, data: Any) {
            output.resolve(name).writeText(JsonOutput.prettyPrint(JsonOutput.toJson(data)) + "\n")
        }
        writeJson("cyclonedx-debug-runtime.json", mapOf(
            "bomFormat" to "CycloneDX", "specVersion" to "1.6", "version" to 1,
            "metadata" to mapOf("component" to mapOf("type" to "application", "name" to rootRef, "bom-ref" to rootRef)),
            "components" to components, "dependencies" to edges,
        ))
        writeJson("debug-runtime-license-inventory.json", inventory)
        logger.lifecycle("Inventoried ${modules.size} Debug runtime Maven components")
    }
}

fun org.w3c.dom.NodeList.elements(): List<Element> =
    (0 until length).mapNotNull { item(it) as? Element }

fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use { stream ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count == -1) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}
