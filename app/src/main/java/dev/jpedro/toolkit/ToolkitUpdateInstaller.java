package dev.jpedro.toolkit;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;

public final class ToolkitUpdateInstaller {
    private static final long MAX_DOWNLOAD_BYTES = 256L * 1024 * 1024;

    private ToolkitUpdateInstaller() {}

    public static String open(Context context, String url) {
        try {
            if (!ToolkitUpdates.isReleaseApk(url)) {
                context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Opened update source.";
            }
            if (!context.getPackageManager().canRequestPackageInstalls()) {
                Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.fromParts("package", context.getPackageName(), null));
                context.startActivity(settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "Allow Toolkit to install unknown apps, then tap Download again.";
            }

            File apk = download(context, url);
            Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".files", apk);
            Intent install = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(install);
            return "Opened Android's installer. Confirm the update there.";
        } catch (IOException | RuntimeException error) {
            return "Could not open update: " + error.getMessage();
        }
    }

    private static File download(Context context, String url) throws IOException {
        File directory = new File(context.getCacheDir(), "installer");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Cannot create the installer cache");
        }
        File staging = File.createTempFile("toolkit-update-", ".apk", directory);
        HttpURLConnection connection = null;
        try {
            connection = ToolkitUpdates.openConnection(new URL(url));
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("GitHub returned HTTP " + status);
            long expected = connection.getContentLengthLong();
            if (expected > MAX_DOWNLOAD_BYTES) throw new IOException("The APK is too large");
            try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(staging)) {
                byte[] buffer = new byte[16 * 1024];
                long total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_DOWNLOAD_BYTES) throw new IOException("The APK is too large");
                    output.write(buffer, 0, count);
                }
                if (expected >= 0 && total != expected) throw new IOException("Download was incomplete");
            }

            verifyPackage(context, staging);
            File apk = new File(directory, "jpedrotoolkit_update.apk");
            if (!staging.renameTo(apk)) throw new IOException("Cannot save the downloaded APK");
            return apk;
        } finally {
            if (connection != null) connection.disconnect();
            staging.delete();
        }
    }

    @SuppressWarnings("deprecation")
    private static void verifyPackage(Context context, File apk) throws IOException {
        PackageManager packages = context.getPackageManager();
        PackageInfo downloaded = packages.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNATURES);
        if (downloaded == null || !context.getPackageName().equals(downloaded.packageName)) {
            throw new IOException("The download is not a Toolkit APK");
        }
        try {
            PackageInfo installed = packages.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
            if (downloaded.signatures == null || !Arrays.equals(installed.signatures, downloaded.signatures)) {
                throw new IOException("The update uses a different signing key from this installation");
            }
        } catch (PackageManager.NameNotFoundException error) {
            throw new IOException("Cannot read Toolkit's installed signing information", error);
        }
    }
}
