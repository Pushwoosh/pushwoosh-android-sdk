/*
 *
 * Copyright (c) 2017. Pushwoosh Inc. (http://www.pushwoosh.com)
 *
 * Permission is hereby granted, free of charge, to any person obtaining
 * a copy of this software and associated documentation files (the
 * "Software"), to deal in the Software without restriction, including
 * without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to
 * the following conditions:
 *
 * (i) the original and/or modified Software should be used exclusively to work with Pushwoosh services,
 *
 * (ii) the above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
 * LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
 * OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

package com.pushwoosh.inapp.network.downloader;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;
import androidx.core.util.Pair;

import com.pushwoosh.inapp.event.InAppEvent;
import com.pushwoosh.inapp.network.model.Resource;
import com.pushwoosh.inapp.storage.InAppFolderProvider;
import com.pushwoosh.internal.event.EventBus;
import com.pushwoosh.internal.utils.FileUtils;
import com.pushwoosh.internal.utils.PWLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class InAppDownloader {
    private static final String TAG = "[InApp]InAppDownloader";

    @VisibleForTesting
    static final String ARCHIVE_MD5_MARKER = ".pushwoosh-archive-md5";

    private final Object mutex = new Object();
    private final InAppFolderProvider inAppFolderProvider;
    private final FileHashChecker fileHashChecker = new FileHashChecker();

    public InAppDownloader(InAppFolderProvider inAppFolderProvider) {
        this.inAppFolderProvider = inAppFolderProvider;
    }

    @WorkerThread
    public DownloadResult downloadAndDeploy(List<Resource> resources) {
        if (resources == null || resources.isEmpty()) {
            return DownloadResult.empty();
        }

        synchronized (mutex) {
            final ArrayList<Resource> deployed = new ArrayList<>(resources.size());
            final ArrayList<Resource> failed = new ArrayList<>();

            for (Resource inapp : resources) {
                if (downloadAndDeployResource(inapp)) {
                    deployed.add(inapp);
                    EventBus.sendEvent(new InAppEvent(InAppEvent.EventType.DEPLOYED, inapp));
                } else {
                    failed.add(inapp);
                    EventBus.sendEvent(new InAppEvent(InAppEvent.EventType.DEPLOY_FAILED, inapp));
                }
            }

            return new DownloadResult(deployed, failed);
        }
    }

    private boolean downloadAndDeployResource(Resource inapp) {
        deleteInAppFolder(inapp.getCode());

        File target = inAppFolderProvider.getInAppFolder(inapp.getCode());
        String hash = inapp.getHash();
        if (hash != null && !hash.isEmpty() && target != null) {
            File source = findSourceFolder(hash, target);
            if (source != null && copyFromSource(source, target, inapp)) {
                writeMarker(target, hash);
                return true;
            }
        }

        return downloadAndUnzip(inapp);
    }

    @Nullable private File findSourceFolder(@NonNull String hash, @NonNull File exclude) {
        for (File folder : inAppFolderProvider.listInAppFolders()) {
            if (folder.equals(exclude)) {
                continue;
            }
            File marker = new File(folder, ARCHIVE_MD5_MARKER);
            if (!marker.isFile()) {
                continue;
            }
            try {
                String markerHash = FileUtils.readFile(marker);
                if (markerHash != null && hash.equals(markerHash.trim())) {
                    return folder;
                }
            } catch (IOException e) {
                PWLog.noise(TAG, String.format("Failed to read archive marker in folder: %s", folder.getName()), e);
            }
        }
        return null;
    }

    private boolean copyFromSource(File source, File target, Resource inapp) {
        File sourceMarker = new File(source, ARCHIVE_MD5_MARKER);
        try {
            // The marker is written only after a complete copy: a copy cut short must not leave a marked folder.
            FileUtils.copyDirectory(source, target, f -> !f.equals(sourceMarker));
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            FileUtils.deleteDirectory(target);
            PWLog.warn(
                    TAG,
                    String.format(
                            "Failed to copy resource %s from folder of %s, downloading instead",
                            inapp.getCode(), source.getName()),
                    e);
            return false;
        }

        PWLog.info(TAG, String.format("Deployed resource %s from folder of %s", inapp.getCode(), source.getName()));
        return true;
    }

    private boolean downloadAndUnzip(Resource inapp) {
        File zip = null;
        try {
            zip = downloadZipFile(inapp);
            if (zip == null) {
                PWLog.error(
                        TAG,
                        String.format(
                                "Failed to download ZIP file for resource: %s, url: %s",
                                inapp.getCode(), inapp.getUrl()));
                return false;
            }

            if (!checkZipFile(inapp, zip)) {
                PWLog.error(
                        TAG,
                        String.format(
                                "ZIP file validation failed (hash mismatch) for resource: %s, url: %s",
                                inapp.getCode(), inapp.getUrl()));
                return false;
            }

            AtomicBoolean entryLost = new AtomicBoolean();
            File deployDir = unzip(inapp, zip, entryLost);
            if (deployDir == null) {
                File partialDir = inAppFolderProvider.getInAppFolder(inapp.getCode());
                if (partialDir != null) {
                    writeMarker(partialDir, null);
                }
                PWLog.error(TAG, String.format("Failed to extract ZIP file for resource: %s", inapp.getCode()));
                return false;
            }

            PWLog.info(TAG, String.format("Successfully deployed resource: %s", inapp.getCode()));
            if (entryLost.get()) {
                // No marker: an incomplete folder must not become a copy source, the next deploy downloads again.
                writeMarker(deployDir, null);
                PWLog.warn(
                        TAG,
                        String.format(
                                "Resource %s lost an archive entry on extraction, its folder will not be reused",
                                inapp.getCode()));
                return true;
            }

            String hash = inapp.getHash();
            writeMarker(deployDir, hash != null && !hash.isEmpty() ? hash : FileUtils.getMd5Hash(zip));
            return true;
        } finally {
            deleteArchive(inapp);
        }
    }

    @Nullable private File archiveFile(Resource inapp) {
        File cacheDir = inAppFolderProvider.getCacheDir();
        return cacheDir != null ? new File(cacheDir, inapp.getCode() + ".zip") : null;
    }

    private void deleteArchive(Resource inapp) {
        File archive = archiveFile(inapp);
        if (archive != null) {
            //noinspection ResultOfMethodCallIgnored
            archive.delete();
        }
    }

    private void writeMarker(@NonNull File folder, @Nullable String md5) {
        File marker = new File(folder, ARCHIVE_MD5_MARKER);
        // The archive may ship its own entry under the marker name, a directory included: drop it before writing.
        //noinspection ResultOfMethodCallIgnored
        FileUtils.deleteDirectory(marker);
        if (md5 == null || md5.isEmpty()) {
            return;
        }

        try (OutputStream out = new FileOutputStream(marker)) {
            out.write(md5.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            FileUtils.deleteDirectory(marker);
            PWLog.warn(TAG, String.format("Failed to write archive marker for folder: %s", folder.getName()), e);
        }
    }

    private void deleteInAppFolder(String code) {
        File inAppFolder = inAppFolderProvider.getInAppFolder(code);
        if (inAppFolder == null || !inAppFolder.exists()) {
            return;
        }

        PWLog.noise(TAG, String.format("Deleting old files for resource: %s", code));
        // Marker goes first: a folder delete cut short must not leave a partial folder that still serves as a source.
        //noinspection ResultOfMethodCallIgnored
        new File(inAppFolder, ARCHIVE_MD5_MARKER).delete();
        //noinspection ResultOfMethodCallIgnored
        FileUtils.deleteDirectory(inAppFolder);
    }

    @Nullable private File downloadZipFile(Resource resource) {
        PWLog.noise(
                TAG,
                String.format("Downloading ZIP file for resource: %s from: %s", resource.getCode(), resource.getUrl()));
        EventBus.sendEvent(new InAppEvent(InAppEvent.EventType.DOWNLOADING_ZIP, resource));

        final File destinationFile = archiveFile(resource);
        if (destinationFile == null) {
            PWLog.error(TAG, "Cache directory is not available");
            return null;
        }

        final File zip = FileUtils.downloadFile(resource.getUrl(), destinationFile);
        if (zip == null) {
            return null;
        }

        PWLog.noise(TAG, String.format("ZIP file downloaded successfully for resource: %s", resource.getCode()));
        EventBus.sendEvent(new InAppEvent(InAppEvent.EventType.DOWNLOADED_ZIP, resource));

        return zip;
    }

    private boolean checkZipFile(Resource inapp, File zip) {
        return fileHashChecker.check(new Pair<>(zip, inapp));
    }

    @Nullable private File unzip(Resource inapp, File zip, AtomicBoolean entryLost) {
        PWLog.noise(TAG, String.format("Extracting ZIP file for resource: %s", inapp.getCode()));

        File deployDir = inAppFolderProvider.getInAppFolder(inapp.getCode());
        File result = FileUtils.unzip(zip, deployDir, entryLost);

        PWLog.noise(
                TAG,
                String.format(
                        "ZIP extraction %s for resource: %s",
                        result != null ? "succeeded" : "failed", inapp.getCode()));

        return result;
    }

    public void removeResourceFiles(String code) {
        synchronized (mutex) {
            deleteInAppFolder(code);
        }
    }
}
