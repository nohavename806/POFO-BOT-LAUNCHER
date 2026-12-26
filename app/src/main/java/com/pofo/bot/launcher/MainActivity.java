package com.pofo.bot.launcher;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.*;
import android.widget.Toast;

import java.io.*;
import java.util.zip.*;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {

    private WebView web;
    private File storage;
    private static final int PICK_FILE = 100;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);

        storage = new File(getFilesDir(), "pofo");
        storage.mkdirs();

        web = new WebView(this);
        setContentView(web);

        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(true);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setAllowFileAccessFromFileURLs(false);
        web.getSettings().setAllowUniversalAccessFromFileURLs(false);
        web.getSettings().setBlockNetworkLoads(true);

        web.addJavascriptInterface(new Bridge(), "POFO");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view, WebResourceRequest request) {
                return true;
            }
        });

        loadHome();
    }

    private void loadHome() {
        web.loadUrl("file:///android_asset/index.html");
    }

    public class Bridge {

        @JavascriptInterface
        public void importFiles() {
            runOnUiThread(() -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.setType("*/*");
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(intent, PICK_FILE);
            });
        }

        @JavascriptInterface
        public String getFiles() {
            JSONArray result = new JSONArray();
            File[] files = storage.listFiles();

            if (files != null) {
                for (File file : files) {
                    try {
                        JSONObject item = new JSONObject();
                        item.put("name", file.getName());
                        item.put("size", file.length());
                        result.put(item);
                    } catch (Exception ignored) {}
                }
            }

            return result.toString();
        }

        @JavascriptInterface
        public void loadInterface() {
            runOnUiThread(() -> {
                File html = new File(storage, "index.html");

                if (html.isFile()) {
                    web.loadUrl(Uri.fromFile(html).toString());
                } else {
                    Toast.makeText(
                        MainActivity.this,
                        "Сначала импортируйте index.html",
                        Toast.LENGTH_SHORT
                    ).show();
                }
            });
        }

        @JavascriptInterface
        public void home() {
            runOnUiThread(() -> loadHome());
        }

        @JavascriptInterface
        public String getVersion() {
            return "1.0";
        }
    }

    private String getName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(
                uri, null, null, null, null)) {

            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(
                    OpenableColumns.DISPLAY_NAME);

                if (index >= 0) {
                    return new File(cursor.getString(index)).getName();
                }
            }
        } catch (Exception ignored) {}

        return "imported_file";
    }

    private void copy(InputStream input, OutputStream output)
            throws IOException {

        byte[] buffer = new byte[65536];
        int count;

        while ((count = input.read(buffer)) != -1) {
            output.write(buffer, 0, count);
        }
    }

    private void unpack(File archive) throws IOException {
        String root = storage.getCanonicalPath() + File.separator;

        try (ZipInputStream zip = new ZipInputStream(
                new FileInputStream(archive))) {

            ZipEntry entry;
            long total = 0;
            int entries = 0;
            byte[] buffer = new byte[65536];

            while ((entry = zip.getNextEntry()) != null) {

                if (++entries > 10000) {
                    throw new IOException("Too many files");
                }

                File output = new File(storage, entry.getName());

                if (!output.getCanonicalPath().startsWith(root)) {
                    throw new IOException("Invalid ZIP path");
                }

                if (entry.isDirectory()) {
                    output.mkdirs();
                } else {
                    output.getParentFile().mkdirs();

                    try (FileOutputStream out =
                            new FileOutputStream(output)) {

                        int count;
                        while ((count = zip.read(buffer)) != -1) {
                            total += count;

                            if (total > 4294967296L) {
                                throw new IOException("Archive too large");
                            }

                            out.write(buffer, 0, count);
                        }
                    }
                }

                zip.closeEntry();
            }
        }
    }

    private void importFile(Uri uri) throws IOException {
        String name = getName(uri);
        File output = new File(storage, name);

        if (!output.getCanonicalPath().startsWith(
                storage.getCanonicalPath() + File.separator)) {
            throw new IOException("Invalid filename");
        }

        try (
            InputStream input = getContentResolver().openInputStream(uri);
            FileOutputStream out = new FileOutputStream(output)
        ) {
            if (input == null) {
                throw new IOException("Cannot open file");
            }
            copy(input, out);
        }

        if (name.endsWith(".zip") || name.endsWith(".pofo")) {
            unpack(output);
        }
    }

    @Override
    protected void onActivityResult(
            int request, int result, Intent data) {

        super.onActivityResult(request, result, data);

        if (request != PICK_FILE ||
            result != RESULT_OK || data == null) {
            return;
        }

        Toast.makeText(this,
            "Импорт файлов...",
            Toast.LENGTH_SHORT).show();

        new Thread(() -> {
            try {
                if (data.getClipData() != null) {
                    for (int i = 0;
                         i < data.getClipData().getItemCount(); i++) {

                        importFile(data.getClipData()
                            .getItemAt(i).getUri());
                    }
                } else if (data.getData() != null) {
                    importFile(data.getData());
                }

                runOnUiThread(() -> {
                    loadHome();
                    Toast.makeText(this,
                        "Файлы загружены",
                        Toast.LENGTH_SHORT).show();
                });

            } catch (Exception e) {
                runOnUiThread(() ->
                    Toast.makeText(this,
                        "Ошибка: " + e.getMessage(),
                        Toast.LENGTH_LONG).show()
                );
            }
        }).start();
    }

    @Override
    public void onBackPressed() {
        loadHome();
    }
}
