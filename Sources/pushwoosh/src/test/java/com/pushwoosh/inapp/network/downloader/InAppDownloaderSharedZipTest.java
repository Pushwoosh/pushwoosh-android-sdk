package com.pushwoosh.inapp.network.downloader;

import static com.pushwoosh.inapp.event.InAppEvent.EventType.DEPLOYED;
import static com.pushwoosh.inapp.event.InAppEvent.EventType.DOWNLOADING_ZIP;
import static com.pushwoosh.inapp.network.downloader.InAppDownloader.ARCHIVE_MD5_MARKER;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mockStatic;

import android.content.Context;

import com.pushwoosh.inapp.event.InAppEvent;
import com.pushwoosh.inapp.network.model.InAppLayout;
import com.pushwoosh.inapp.network.model.Resource;
import com.pushwoosh.inapp.storage.ContextInAppFolderProvider;
import com.pushwoosh.internal.event.EventBus;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import mockwebserver3.Dispatcher;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import mockwebserver3.SocketEffect;
import okio.Buffer;

@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.LEGACY)
@Config(manifest = "AndroidManifest.xml")
public class InAppDownloaderSharedZipTest {

    private interface Behavior {
        MockResponse respond() throws InterruptedException;
    }

    private static final String FOREIGN_MD5 = "deadbeefdeadbeefdeadbeefdeadbeef";

    private static final Map<String, byte[]> Z1_ENTRIES = entries(
            "index.html", "<html>one</html>", "pushwoosh.json", "{\"localization\":{}}", "img/logo.png", "PNG-1");
    private static final Map<String, byte[]> Z2_ENTRIES = entries(
            "index.html", "<html>two</html>", "pushwoosh.json", "{\"localization\":{}}", "img/logo.png", "PNG-1");

    private final Map<String, Behavior> behaviors = new ConcurrentHashMap<>();
    private final Map<String, Integer> requestsByPath = new ConcurrentHashMap<>();

    private MockWebServer server;
    private ContextInAppFolderProvider provider;
    private InAppDownloader downloader;
    private File cacheDir;
    private byte[] z1;
    private byte[] z2;
    private String h1;
    private String h2;

    @Before
    public void setUp() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        wipeContents(context.getDir("htmls", Context.MODE_PRIVATE));
        cacheDir = context.getCacheDir();
        wipeContents(cacheDir);

        provider = new ContextInAppFolderProvider(context);
        downloader = new InAppDownloader(provider);

        z1 = zip(Z1_ENTRIES);
        z2 = zip(Z2_ENTRIES);
        h1 = md5(z1);
        h2 = md5(z2);

        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
                String path = request.getTarget();
                int query = path.indexOf('?');
                String bare = query < 0 ? path : path.substring(0, query);
                requestsByPath.merge(bare, 1, Integer::sum);
                Behavior behavior = behaviors.get(bare);
                return behavior != null
                        ? behavior.respond()
                        : new MockResponse.Builder().code(404).build();
            }
        });
        server.start();
    }

    @After
    public void tearDown() throws Exception {
        server.close();
    }

    // Verifies that three codes sharing one archive hash cause one request and get the full content each.
    @Test
    public void sharedHash_threeCodes_oneRequest_fullContentEverywhere() throws Exception {
        serve("/69394.zip", z1);

        try (MockedStatic<EventBus> bus = mockStatic(EventBus.class)) {
            assertDeployed(deploy(res("A", "/69394.zip", "100", 100L, h1)));
            assertDeployed(deploy(res("B", "/69394.zip", "200", 200L, h1)));
            assertDeployed(deploy(res("C", "/69394.zip", "300", 300L, h1)));

            assertEquals(1, server.getRequestCount());
            for (String c : Arrays.asList("A", "B", "C")) {
                assertMapsEqual(Z1_ENTRIES, contentOf(folder(c)));
            }
            assertTrue(types(bus, "A").contains(DOWNLOADING_ZIP));
            assertEquals(Collections.singletonList(DEPLOYED), types(bus, "B"));
            assertEquals(Collections.singletonList(DEPLOYED), types(bus, "C"));
        }
    }

    // Verifies that a code with a different archive hash makes its own request.
    @Test
    public void differentHash_separateRequest() throws Exception {
        serve("/z1.zip", z1);
        serve("/z2.zip", z2);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));
        assertDeployed(deploy(res("B", "/z2.zip", "1", 1L, h2)));

        assertEquals(2, server.getRequestCount());
        assertMapsEqual(Z2_ENTRIES, contentOf(folder("B")));
    }

    // Verifies that a resource without a hash downloads even when a folder with the same archive is ready.
    @Test
    public void emptyHash_withReadySource_stillDownloads() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));
        assertDeployed(deploy(res("B", "/z1.zip", "2", 2L, "")));

        assertEquals(2, server.getRequestCount());
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("B")));
    }

    // Verifies that a folder deployed from a hashless resource still serves a neighbour carrying its archive hash.
    @Test
    public void sourceDeployedWithEmptyHash_servesHashedNeighbour() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, "")));
        assertDeployed(deploy(res("B", "/z1.zip", "2", 2L, h1)));

        assertEquals(1, server.getRequestCount());
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("B")));
        assertEquals(h1, markerOf("A"));
    }

    // Verifies that an archive failing the md5 check is not deployed and its folder never becomes a source.
    @Test
    public void md5Mismatch_failsAndDoesNotBecomeSource() throws Exception {
        serve("/bad.zip", z2);
        serve("/z1.zip", z1);

        DownloadResult a = deploy(res("A", "/bad.zip", "1", 1L, h1));
        assertEquals(1, a.getFailed().size());
        assertFalse(folder("A").exists());

        assertDeployed(deploy(res("B", "/z1.zip", "1", 1L, h1)));

        assertEquals(2, server.getRequestCount());
        assertEquals(Integer.valueOf(1), requestsByPath.get("/z1.zip"));
    }

    // Verifies that a folder removed through removeResourceFiles is no longer a source.
    @Test
    public void sourceRemoved_neighbourDownloads() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));
        downloader.removeResourceFiles("A");
        assertDeployed(deploy(res("B", "/z1.zip", "2", 2L, h1)));

        assertEquals(2, server.getRequestCount());
    }

    // Verifies that a folder without a marker, as left by an older SDK, is not a source.
    @Test
    public void markerMissing_legacyFolder_neighbourDownloads() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));
        assertTrue(new File(folder("A"), ARCHIVE_MD5_MARKER).delete());
        assertDeployed(deploy(res("B", "/z1.zip", "2", 2L, h1)));

        assertEquals(2, server.getRequestCount());
    }

    // Verifies that a failed copy falls back to the network and leaves nothing of the copy behind.
    @Test
    public void copyFails_fallsBackToNetwork_noLeftovers() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));
        File folderA = folder("A");
        Files.createSymbolicLink(new File(folderA, "broken").toPath(), new File(folderA, "missing-target").toPath());

        DownloadResult b = deploy(res("B", "/z1.zip", "2", 2L, h1));

        assertEquals(2, server.getRequestCount());
        assertEquals(1, b.getSuccess().size());
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("B")));
    }

    // Verifies that a failed copy followed by a failed download leaves no partial copy of the folder.
    @Test
    public void copyFails_thenDownloadFails_noPartialCopyLeft() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));
        File folderA = folder("A");
        Files.createSymbolicLink(new File(folderA, "broken").toPath(), new File(folderA, "missing-target").toPath());

        DownloadResult b = deploy(res("B", "/gone.zip", "2", 2L, h1));

        assertEquals(1, b.getFailed().size());
        assertFalse(folder("B").exists());
    }

    // Verifies that a copy failing midway leaves no marker in its target, so a third code never copies from it.
    @Test
    public void copyFailsMidway_targetNotASource_thirdCodeDownloads() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));
        breakEntryListedAfterMarker(folder("A"));
        assertEquals(1, deploy(res("B", "/gone.zip", "2", 2L, h1)).getFailed().size());
        assertFalse(new File(folder("B"), ARCHIVE_MD5_MARKER).exists());

        downloader.removeResourceFiles("A");
        assertDeployed(deploy(res("C", "/z1.zip", "3", 3L, h1)));

        assertEquals(Integer.valueOf(2), requestsByPath.get("/z1.zip"));
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("C")));
    }

    // Verifies that a code waiting on the mutex behind a download of the same archive copies instead of downloading.
    @Test(timeout = 20_000)
    public void concurrentSameHash_oneRequest() throws Exception {
        CountDownLatch requested = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        behaviors.put("/z1.zip", () -> {
            requested.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                return new MockResponse.Builder().code(500).build();
            }
            return new MockResponse.Builder().body(new Buffer().write(z1)).build();
        });

        AtomicReference<DownloadResult> resultA = new AtomicReference<>();
        AtomicReference<DownloadResult> resultB = new AtomicReference<>();
        Thread t1 = new Thread(() -> resultA.set(deploy(res("A", "/z1.zip", "1", 1L, h1))));
        Thread t2 = new Thread(() -> resultB.set(deploy(res("B", "/z1.zip", "2", 2L, h1))));

        try {
            t1.start();
            if (!requested.await(5, TimeUnit.SECONDS)) {
                fail("first download never reached the server");
            }
            t2.start();
            awaitBlocked(t2);
        } finally {
            release.countDown();
            t1.join(5_000);
            t2.join(5_000);
        }

        assertFalse("first deploy thread did not finish", t1.isAlive());
        assertFalse("second deploy thread did not finish", t2.isAlive());
        assertDeployed(resultA.get());
        assertDeployed(resultB.get());
        assertEquals(1, server.getRequestCount());
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("A")));
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("B")));
    }

    // Verifies that a folder deployed by copy serves as a source after the original folder is removed.
    @Test
    public void copiedFolder_servesAsSource_afterOriginalRemoved() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));
        assertDeployed(deploy(res("B", "/z1.zip", "2", 2L, h1)));
        downloader.removeResourceFiles("A");
        assertDeployed(deploy(res("C", "/z1.zip", "3", 3L, h1)));

        assertEquals(1, server.getRequestCount());
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("C")));
    }

    // Verifies that the downloaded archive is removed from the cache after a successful deploy.
    @Test
    public void cacheClean_afterSuccess() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));

        assertNoCachedArchives();
    }

    // Verifies that the downloaded archive is removed from the cache after an md5 mismatch.
    @Test
    public void cacheClean_afterMd5Mismatch() throws Exception {
        serve("/bad.zip", z2);

        assertEquals(1, deploy(res("A", "/bad.zip", "1", 1L, h1)).getFailed().size());

        assertNoCachedArchives();
    }

    // Verifies that the downloaded archive is removed from the cache after it fails to unzip.
    @Test
    public void cacheClean_afterBrokenZip() throws Exception {
        byte[] notAZip = "not a zip".getBytes(StandardCharsets.UTF_8);
        serve("/broken.zip", notAZip);

        assertEquals(
                1,
                deploy(res("A", "/broken.zip", "1", 1L, md5(notAZip)))
                        .getFailed()
                        .size());

        assertNoCachedArchives();
    }

    // Verifies that a partially downloaded archive is removed from the cache after the download fails.
    @Test
    public void cacheClean_afterInterruptedDownload() throws Exception {
        behaviors.put(
                "/cut.zip",
                () -> new MockResponse.Builder()
                        .body(new Buffer().write(z1))
                        .onResponseBody(new SocketEffect.CloseSocket())
                        .build());

        assertEquals(1, deploy(res("A", "/cut.zip", "1", 1L, h1)).getFailed().size());
        assertNotNull("the download never reached the server", requestsByPath.get("/cut.zip"));

        assertNoCachedArchives();
    }

    // Verifies that new content for codes sharing an old hash is downloaded once and reaches every code.
    @Test
    public void contentUpdate_siblingsWithOldHash_oneNewRequest() throws Exception {
        serve("/rm.zip", z1);
        assertDeployed(deploy(res("A", "/rm.zip", "1", 1L, h1)));
        assertDeployed(deploy(res("B", "/rm.zip", "1", 1L, h1)));
        assertEquals(1, server.getRequestCount());

        serve("/rm.zip", z2);
        assertDeployed(deploy(res("A", "/rm.zip", "2", 2L, h2)));
        assertDeployed(deploy(res("B", "/rm.zip", "2", 2L, h2)));

        assertEquals(2, server.getRequestCount());
        assertMapsEqual(Z2_ENTRIES, contentOf(folder("A")));
        assertMapsEqual(Z2_ENTRIES, contentOf(folder("B")));
    }

    // Verifies that a marker-named entry shipped in the archive is replaced by the real archive md5.
    @Test
    public void archiveContainsMarkerName_markerReflectsRealMd5() throws Exception {
        Map<String, byte[]> z3Entries = new LinkedHashMap<>(Z1_ENTRIES);
        z3Entries.put(ARCHIVE_MD5_MARKER, FOREIGN_MD5.getBytes(StandardCharsets.UTF_8));
        byte[] z3 = zip(z3Entries);
        serve("/z3.zip", z3);
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z3.zip", "1", 1L, md5(z3))));
        assertEquals(md5(z3), markerOf("A"));

        DownloadResult b = deploy(res("B", "/z1.zip", "1", 1L, FOREIGN_MD5));

        assertEquals(2, server.getRequestCount());
        assertEquals(1, b.getFailed().size());
    }

    // Verifies that redeploying the only code holding an archive downloads it again.
    @Test
    public void redeploySameCode_onlyHolder_downloadsAgain() throws Exception {
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z1.zip", "1", 1L, h1)));
        assertDeployed(deploy(res("A", "/z1.zip", "2", 2L, h1)));

        assertEquals(2, server.getRequestCount());
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("A")));
        assertEquals(h1, markerOf("A"));
    }

    // Verifies that an extraction that lost an entry leaves no marker, so a neighbour downloads the archive itself.
    @Test
    public void unzipLosesEntry_noMarker_neighbourDownloads() throws Exception {
        // "img" is written as a file first, so the entry "img/logo.png" cannot be created.
        byte[] archive = zip(entries("index.html", "<html>one</html>", "img", "PNG-0", "img/logo.png", "PNG-1"));
        String hash = md5(archive);
        serve("/z.zip", archive);

        assertDeployed(deploy(res("A", "/z.zip", "1", 1L, hash)));
        assertFalse(new File(folder("A"), ARCHIVE_MD5_MARKER).exists());
        assertFalse(new File(folder("A"), "img/logo.png").exists());

        assertDeployed(deploy(res("B", "/z.zip", "2", 2L, hash)));

        assertEquals(2, server.getRequestCount());
    }

    // Verifies that a marker-named entry shipped in an archive that lost an entry does not make the folder a source.
    @Test
    public void unzipLosesEntry_archiveShipsMarker_neighbourDownloads() throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put(ARCHIVE_MD5_MARKER, h1.getBytes(StandardCharsets.UTF_8));
        // "img" is written as a file first, so the entry "img/logo.png" cannot be created.
        entries.putAll(entries("index.html", "<html>one</html>", "img", "PNG-0", "img/logo.png", "PNG-1"));
        byte[] archive = zip(entries);
        serve("/z.zip", archive);
        serve("/z1.zip", z1);

        assertDeployed(deploy(res("A", "/z.zip", "1", 1L, md5(archive))));
        assertFalse(new File(folder("A"), ARCHIVE_MD5_MARKER).exists());

        assertDeployed(deploy(res("B", "/z1.zip", "1", 1L, h1)));

        assertEquals(Integer.valueOf(1), requestsByPath.get("/z1.zip"));
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("B")));
    }

    // Verifies that a marker-named entry left by an extraction failing midway does not make the folder a source.
    @Test
    public void unzipFailsMidway_archiveShipsMarker_neighbourDownloads() throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put(ARCHIVE_MD5_MARKER, h1.getBytes(StandardCharsets.UTF_8));
        entries.putAll(Z1_ENTRIES);
        byte[] archive = corruptDeflateStream(zip(entries), "index.html");
        serve("/z.zip", archive);
        serve("/z1.zip", z1);

        assertEquals(
                1, deploy(res("A", "/z.zip", "1", 1L, md5(archive))).getFailed().size());
        assertTrue(folder("A").isDirectory());
        assertFalse(new File(folder("A"), ARCHIVE_MD5_MARKER).exists());

        assertDeployed(deploy(res("B", "/z1.zip", "1", 1L, h1)));

        assertEquals(Integer.valueOf(1), requestsByPath.get("/z1.zip"));
        assertMapsEqual(Z1_ENTRIES, contentOf(folder("B")));
    }

    private void serve(String path, byte[] body) {
        behaviors.put(
                path,
                () -> new MockResponse.Builder().body(new Buffer().write(body)).build());
    }

    private DownloadResult deploy(Resource r) {
        return downloader.downloadAndDeploy(Collections.singletonList(r));
    }

    private Resource res(String code, String path, String ts, long updated, String hash) {
        return new Resource(
                code, server.url(path + "?ts=" + ts).toString(), hash, updated, InAppLayout.FULLSCREEN, null, false, 0);
    }

    private File folder(String code) {
        File folder = provider.getInAppFolder(code);
        assertNotNull(folder);
        return folder;
    }

    private String markerOf(String code) throws IOException {
        File marker = new File(folder(code), ARCHIVE_MD5_MARKER);
        return new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim();
    }

    private void assertNoCachedArchives() {
        File[] archives = cacheDir.listFiles(f -> f.getName().endsWith(".zip"));
        assertNotNull(archives);
        assertEquals(Collections.emptyList(), Arrays.asList(archives));
    }

    private static void assertDeployed(DownloadResult result) {
        assertNotNull(result);
        assertEquals(1, result.getSuccess().size());
        assertTrue(result.getFailed().isEmpty());
    }

    private static List<InAppEvent.EventType> types(MockedStatic<EventBus> bus, String code) {
        ArgumentCaptor<InAppEvent> captor = ArgumentCaptor.forClass(InAppEvent.class);
        bus.verify(() -> EventBus.sendEvent(captor.capture()), Mockito.atLeast(0));
        List<InAppEvent.EventType> types = new ArrayList<>();
        for (InAppEvent e : captor.getAllValues()) {
            if (code.equals(e.getCode())) {
                types.add(e.getType());
            }
        }
        return types;
    }

    private static void awaitBlocked(Thread t) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (t.getState() != Thread.State.BLOCKED) {
            if (System.currentTimeMillis() > deadline) {
                fail("second deploy never blocked on the downloader mutex, state: " + t.getState());
            }
            Thread.sleep(5);
        }
    }

    // Adds an unreadable entry that the directory listing returns after the marker, so a copy fails past the marker.
    private static void breakEntryListedAfterMarker(File folder) throws IOException {
        assertTrue(new File(folder, ARCHIVE_MD5_MARKER).isFile());
        for (int i = 0; i < 256; i++) {
            File broken = new File(folder, "broken-" + i);
            Files.createSymbolicLink(broken.toPath(), new File(folder, "missing-target").toPath());
            List<String> listing = Arrays.asList(folder.list());
            if (listing.indexOf(broken.getName()) > listing.indexOf(ARCHIVE_MD5_MARKER)) {
                return;
            }
            Files.delete(broken.toPath());
        }
        throw new AssertionError("no entry name is listed after the marker in " + folder);
    }

    private static void assertMapsEqual(Map<String, byte[]> expected, Map<String, byte[]> actual) {
        assertEquals(asText(expected), asText(actual));
    }

    private static Map<String, String> asText(Map<String, byte[]> map) {
        Map<String, String> text = new TreeMap<>();
        for (Map.Entry<String, byte[]> e : map.entrySet()) {
            if (!e.getKey().endsWith("/")) {
                text.put(e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8));
            }
        }
        return text;
    }

    private static Map<String, byte[]> contentOf(File codeFolder) throws IOException {
        Map<String, byte[]> content = new TreeMap<>();
        collect(codeFolder, "", content);
        content.remove(ARCHIVE_MD5_MARKER);
        return content;
    }

    private static void collect(File dir, String prefix, Map<String, byte[]> into) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            String name = prefix + child.getName();
            if (child.isDirectory()) {
                collect(child, name + "/", into);
            } else {
                into.put(name, Files.readAllBytes(child.toPath()));
            }
        }
    }

    private static Map<String, byte[]> entries(String... namesAndTexts) {
        Map<String, byte[]> map = new LinkedHashMap<>();
        for (int i = 0; i < namesAndTexts.length; i += 2) {
            map.put(namesAndTexts[i], namesAndTexts[i + 1].getBytes(StandardCharsets.UTF_8));
        }
        return map;
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(e.getKey()));
                if (!e.getKey().endsWith("/")) {
                    out.write(e.getValue());
                }
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    // Sets an invalid block type at the start of the entry's deflate stream; the central directory stays intact.
    private static byte[] corruptDeflateStream(byte[] archive, String entryName) {
        byte[] name = entryName.getBytes(StandardCharsets.UTF_8);
        byte[] corrupted = archive.clone();
        for (int i = 0; i + 30 + name.length < corrupted.length; i++) {
            boolean localHeader =
                    corrupted[i] == 'P' && corrupted[i + 1] == 'K' && corrupted[i + 2] == 3 && corrupted[i + 3] == 4;
            int nameLength = (corrupted[i + 26] & 0xff) | (corrupted[i + 27] & 0xff) << 8;
            if (localHeader
                    && nameLength == name.length
                    && Arrays.equals(name, Arrays.copyOfRange(corrupted, i + 30, i + 30 + name.length))) {
                int extraLength = (corrupted[i + 28] & 0xff) | (corrupted[i + 29] & 0xff) << 8;
                corrupted[i + 30 + name.length + extraLength] = 0x07;
                return corrupted;
            }
        }
        throw new AssertionError("no local header for " + entryName);
    }

    private static String md5(byte[] data) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("MD5").digest(data)) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static void wipeContents(File dir) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            deleteRecursively(child);
        }
    }

    private static void deleteRecursively(File file) {
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            wipeContents(file);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
