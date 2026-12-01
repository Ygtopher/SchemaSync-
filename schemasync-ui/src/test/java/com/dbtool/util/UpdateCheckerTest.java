package com.dbtool.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for In-App UpdateChecker SemVer evaluation and Delta Patch Engine.
 */
public class UpdateCheckerTest {

    @TempDir
    Path tempDir;

    @Test
    void testNewerPatchVersion() {
        assertTrue(UpdateChecker.isNewerVersion("1.6.1", "1.6.0"));
        assertTrue(UpdateChecker.isNewerVersion("v1.6.1", "1.6.0"));
        assertTrue(UpdateChecker.isNewerVersion("1.6.1", "v1.6.0"));
        assertTrue(UpdateChecker.isNewerVersion("v1.6.1", "v1.6.0"));
    }

    @Test
    void testNewerMinorAndMajorVersion() {
        assertTrue(UpdateChecker.isNewerVersion("1.7.0", "1.6.1"));
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "1.6.1"));
        assertTrue(UpdateChecker.isNewerVersion("1.10.0", "1.9.5"));
    }

    @Test
    void testSameVersion() {
        assertFalse(UpdateChecker.isNewerVersion("1.6.0", "1.6.0"));
        assertFalse(UpdateChecker.isNewerVersion("v1.6.0", "1.6.0"));
        assertFalse(UpdateChecker.isNewerVersion("1.6.1", "1.6.1"));
    }

    @Test
    void testOlderVersion() {
        assertFalse(UpdateChecker.isNewerVersion("1.5.1", "1.6.0"));
        assertFalse(UpdateChecker.isNewerVersion("v1.4.0", "1.6.0"));
        assertFalse(UpdateChecker.isNewerVersion("1.6.0", "1.6.1"));
    }

    @Test
    void testPreReleaseSuffixes() {
        assertTrue(UpdateChecker.isNewerVersion("1.7.0-beta1", "1.6.1"));
        assertFalse(UpdateChecker.isNewerVersion("1.6.1-rc1", "1.6.1"));
    }

    @Test
    void testNullOrEmpty() {
        assertFalse(UpdateChecker.isNewerVersion(null, "1.6.0"));
        assertFalse(UpdateChecker.isNewerVersion("", "1.6.0"));
        assertTrue(UpdateChecker.isNewerVersion("1.6.1", null));
        assertTrue(UpdateChecker.isNewerVersion("1.6.1", ""));
    }

    @Test
    void testEnsureLinuxDesktopIntegrationNonFatal() {
        assertDoesNotThrow(() -> UpdateChecker.ensureLinuxDesktopIntegration());
    }

    @Test
    void testApplyDeltaPatchToJarAndLaunch4jExe() throws Exception {
        // 1. Create a base Fat JAR containing a 3rd-party library entry + old com/dbtool/Main.class + old stale class
        File baseJar = tempDir.resolve("SchemaSync.jar").toFile();
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(baseJar))) {
            writeEntry(zos, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMain-Class: com.dbtool.Main\r\n\r\n");
            writeEntry(zos, "org/postgresql/Driver.class", "MOCK_POSTGRES_DRIVER_PAYLOAD_1234567890_ABCDEFGHIJ");
            writeEntry(zos, "com/dbtool/Main.class", "OLD_MAIN_V1");
            writeEntry(zos, "com/dbtool/OldRemovedClass.class", "STALE_CLASS");
        }

        // 2. Create a lightweight Delta Patch JAR containing updated com/dbtool/Main.class, schemasync-core class, and new feature class
        File patchJar = tempDir.resolve("SchemaSync-patch.jar").toFile();
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(patchJar))) {
            writeEntry(zos, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n");
            writeEntry(zos, "com/dbtool/Main.class", "NEW_MAIN_V2_UPDATED");
            writeEntry(zos, "com/dbtool/core/export/ExportProgressMonitor.class", "CORE_CLASS_V2");
            writeEntry(zos, "com/dbtool/NewFeature.class", "BRAND_NEW_FEATURE");
        }

        // 3. Apply delta patch to baseJar -> stagedJar
        File stagedJar = tempDir.resolve("staged_SchemaSync.jar").toFile();
        assertEquals(0L, UpdateChecker.findEmbeddedZipOffset(baseJar));
        assertTrue(UpdateChecker.applyDeltaPatch(baseJar, patchJar, stagedJar));
        assertTrue(stagedJar.exists());

        Map<String, String> entries = readZipEntries(stagedJar, 0);
        assertEquals("MOCK_POSTGRES_DRIVER_PAYLOAD_1234567890_ABCDEFGHIJ", entries.get("org/postgresql/Driver.class"));
        assertEquals("NEW_MAIN_V2_UPDATED", entries.get("com/dbtool/Main.class"));
        assertEquals("CORE_CLASS_V2", entries.get("com/dbtool/core/export/ExportProgressMonitor.class"));
        assertEquals("BRAND_NEW_FEATURE", entries.get("com/dbtool/NewFeature.class"));
        assertFalse(entries.containsKey("com/dbtool/OldRemovedClass.class"), "Stale removed com/dbtool class must be cleaned up");
        assertTrue(entries.get("META-INF/MANIFEST.MF").contains("Main-Class: com.dbtool.Main"));

        // 4. Create a simulated Launch4j .exe wrapper (PE stub prefix + baseJar bytes) and patch it in-place
        File baseExe = tempDir.resolve("SchemaSync.exe").toFile();
        byte[] fakePeHeader = new byte[512];
        fakePeHeader[0] = 'M';
        fakePeHeader[1] = 'Z';
        for (int i = 2; i < fakePeHeader.length; i++) fakePeHeader[i] = (byte) (i & 0x7F);

        try (FileOutputStream fos = new FileOutputStream(baseExe)) {
            fos.write(fakePeHeader);
            fos.write(java.nio.file.Files.readAllBytes(baseJar.toPath()));
        }

        assertEquals(512L, UpdateChecker.findEmbeddedZipOffset(baseExe));
        File stagedExe = tempDir.resolve("staged_SchemaSync.exe").toFile();
        assertTrue(UpdateChecker.applyDeltaPatch(baseExe, patchJar, stagedExe));
        assertEquals(512L, UpdateChecker.findEmbeddedZipOffset(stagedExe));

        Map<String, String> exeEntries = readZipEntries(stagedExe, 512);
        assertEquals("MOCK_POSTGRES_DRIVER_PAYLOAD_1234567890_ABCDEFGHIJ", exeEntries.get("org/postgresql/Driver.class"));
        assertEquals("NEW_MAIN_V2_UPDATED", exeEntries.get("com/dbtool/Main.class"));
        assertEquals("CORE_CLASS_V2", exeEntries.get("com/dbtool/core/export/ExportProgressMonitor.class"));
        assertEquals("BRAND_NEW_FEATURE", exeEntries.get("com/dbtool/NewFeature.class"));
    }

    @Test
    void testApplyDeltaPatchRejectsIncompletePatchMissingCoreModule() throws Exception {
        File baseJar = tempDir.resolve("BaseSchemaSync.jar").toFile();
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(baseJar))) {
            writeEntry(zos, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMain-Class: com.dbtool.Main\r\n\r\n");
            writeEntry(zos, "org/postgresql/Driver.class", "MOCK_POSTGRES_DRIVER_PAYLOAD_1234567890_ABCDEFGHIJ");
            writeEntry(zos, "com/dbtool/Main.class", "OLD_MAIN");
            writeEntry(zos, "com/dbtool/core/export/ExportProgressMonitor.class", "OLD_CORE");
        }

        // Patch JAR missing com/dbtool/core/** classes must be rejected to prevent NoClassDefFoundError on restart
        File incompletePatch = tempDir.resolve("Incomplete-patch.jar").toFile();
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(incompletePatch))) {
            writeEntry(zos, "com/dbtool/Main.class", "UI_ONLY_MAIN");
        }

        File stagedJar = tempDir.resolve("should_not_exist.jar").toFile();
        assertFalse(UpdateChecker.applyDeltaPatch(baseJar, incompletePatch, stagedJar),
                "Delta patch missing com/dbtool/core/ classes must be rejected so updater falls back to full JAR");
        assertFalse(stagedJar.exists());
    }

    @Test
    void testWindowsUpdateBatchCleanSelfDeleteAndTempCleanup() {
        Map<File, File> stagedMap = new java.util.LinkedHashMap<>();
        File targetJar = tempDir.resolve("SchemaSync.jar").toFile();
        File stagedJar = tempDir.resolve("staged_123_SchemaSync.jar").toFile();
        stagedMap.put(targetJar, stagedJar);

        String script = UpdateChecker.buildWindowsInstantUpdateBatch(stagedMap, true);
        assertTrue(script.contains("cd /d \"%TEMP%\""), "Batch must move working dir to %TEMP%");
        assertTrue(script.contains("(goto) 2>nul & del /f /q \"%~f0\" & exit /b 0"),
                "Batch must use clean self-delete idiom so cmd.exe never prints 'The batch file cannot be found.'");
        assertFalse(script.contains("\r\ndel \"%~f0\""), "Must not use bare del %~f0 which causes batch not found error");
        assertTrue(script.contains("del /f /q \"" + stagedJar.getAbsolutePath() + "\""),
                "Batch should delete staged temp file after copy");
    }

    @Test
    void testRepairMojibakeAndFormatReleaseNotes() {
        String garbled = "### ðŸš€ New Features\n- **ðŸŽ›ï¸\uFFFD â–² Compact Grid Toggle**\n- **âš¡ Ctrl+K Command Palette** (`CommandPaletteDialog`)";
        String formatted = UpdateChecker.formatReleaseNotesForDisplay(garbled);

        assertFalse(formatted.contains("ðŸ"), "Mojibake prefix ðŸ must be repaired");
        assertFalse(formatted.contains("â–²"), "Mojibake â–² must be repaired to ▲");
        assertFalse(formatted.contains("###"), "Markdown heading markers must be stripped");
        assertFalse(formatted.contains("**"), "Markdown bold markers must be stripped");
        assertTrue(formatted.contains("🚀 New Features"), "Should contain decoded rocket emoji");
        assertTrue(formatted.contains("▲ Compact Grid Toggle"), "Should contain decoded triangle symbol");
        assertTrue(formatted.contains("⚡ Ctrl+K Command Palette (CommandPaletteDialog)"), "Should contain decoded lightning emoji and clean inline code");
    }

    @Test
    void testSha256AndEcdsaReleaseVerificationBlocksTampering() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = kpg.generateKeyPair();

        File patchJar = tempDir.resolve("SchemaSync-patch.jar").toFile();
        Files.write(patchJar.toPath(), "VALID_RELEASE_BINARY_CONTENT_v2".getBytes(StandardCharsets.UTF_8));
        String validHash = ReleaseVerifier.computeSha256Hex(patchJar);

        String sumsText = validHash + "  SchemaSync-patch.jar\n";
        byte[] sumsBytes = sumsText.getBytes(StandardCharsets.UTF_8);
        byte[] sig = ReleaseVerifier.signDetachedEcdsa(sumsBytes, kp.getPrivate());

        assertTrue(ReleaseVerifier.verifyDetachedEcdsaSignature(sumsBytes, sig, kp.getPublic()));
        Map<String, String> parsed = ReleaseVerifier.parseSha256Sums(sumsText);
        assertDoesNotThrow(() -> UpdateChecker.verifyArtifactAndDeleteOnFailure(patchJar, "SchemaSync-patch.jar", parsed));
        assertTrue(patchJar.exists(), "Valid artifact must remain intact after verification");

        // Tampered manifest fails ECDSA verification
        byte[] tamperedManifest = (validHash + "  EvilBinary.jar\n").getBytes(StandardCharsets.UTF_8);
        assertFalse(ReleaseVerifier.verifyDetachedEcdsaSignature(tamperedManifest, sig, kp.getPublic()));

        // Tampered artifact triggers SecurityException AND removes untrusted binary
        Files.write(patchJar.toPath(), "TAMPERED_MALICIOUS_PAYLOAD".getBytes(StandardCharsets.UTF_8));
        assertThrows(SecurityException.class,
                () -> UpdateChecker.verifyArtifactAndDeleteOnFailure(patchJar, "SchemaSync-patch.jar", parsed));
        assertFalse(patchJar.exists(), "Tampered artifact must be deleted automatically on checksum mismatch");
    }

    private static void writeEntry(ZipOutputStream zos, String name, String content) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static Map<String, String> readZipEntries(File file, long offset) throws Exception {
        Map<String, String> map = new HashMap<>();
        try (FileInputStream fis = new FileInputStream(file)) {
            long skipped = 0;
            while (skipped < offset) {
                skipped += fis.skip(offset - skipped);
            }
            try (ZipInputStream zis = new ZipInputStream(fis)) {
                ZipEntry e;
                byte[] buf = new byte[4096];
                while ((e = zis.getNextEntry()) != null) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    int r;
                    while ((r = zis.read(buf)) != -1) baos.write(buf, 0, r);
                    map.put(e.getName(), baos.toString(StandardCharsets.UTF_8));
                }
            }
        }
        return map;
    }
}
