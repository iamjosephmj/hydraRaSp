package com.github.iamjosephmj.hydra

import org.gradle.testfixtures.ProjectBuilder
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class HydraPluginTest {

    @Test
    fun `generated Hydra accessor ships plaintext and keeps the asset facade`(@TempDir dir: File) {
        val project = ProjectBuilder.builder().build()
        val task = project.tasks.register("genSecrets", GenerateHydraSecretsTask::class.java).get()
        task.secrets.put("apiKey", "sk_live_sample_abc123")
        task.outputDir.set(File(dir, "out"))
        task.generate()

        val gen = File(dir, "out/com/github/iamjosephmj/hydra/Hydra.java").readText()
        // Plaintext by design (2026-12-05): the sweep-gated StrDec.g decode was
        // removed — it blocked consumer apps on cold start (11.6 s ANR on
        // HyperOS). No decryptor, no per-build seed: the secret value ships as
        // a plain constant and secret() returns it directly.
        assertTrue(gen.contains("sk_live_sample_abc123"),
            "generated secret must ship as a plaintext constant")
        assertFalse(gen.contains("StrDec.g("), "no sweep-gated decryptor may remain")
        assertFalse(gen.contains("StrDec.d("), "no ungated decryptor may remain")
        assertFalse(gen.contains("SEED"), "no per-build seed may remain")
        // The asset accessor is a thin facade over the RASP runtime decryptor —
        // all crypto lives in AssetDec (gated on K.g), never inline in hydra.
        assertTrue(gen.contains("byte[] asset(Context ctx, String name)"),
            "generated Hydra must expose asset(Context, name)")
        assertTrue(gen.contains("AssetDec.g(ctx, name)"),
            "Hydra.asset must delegate to the RASP runtime AssetDec.g")
    }
    @Test
    fun `applying hydra to a bare project succeeds and creates the hydra extension`(@TempDir dir: File) {
        File(dir, "settings.gradle.kts").writeText("""rootProject.name = "probe"""")
        File(dir, "build.gradle.kts").writeText(
            """
            plugins { id("com.github.iamjosephmj.hydra") }
            // No Android plugin here: assert hydra applies cleanly and creates
            // its DSL extension. The runtime-repo injection + DeviceIntelligence
            // delegation only wire when an Android plugin is present, which the
            // sample app's release build exercises end-to-end.
            tasks.register("probe") {
                doLast {
                    require(project.extensions.findByName("hydra") != null) {
                        "hydra extension was not created"
                    }
                }
            }
            """.trimIndent()
        )
        val result = GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments("probe")
            .build()
        assertTrue(result.output.contains("BUILD SUCCESSFUL"))
    }
}
