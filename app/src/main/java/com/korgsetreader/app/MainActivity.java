package com.korgsetreader.app;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.documentfile.provider.DocumentFile;

import com.korgsetreader.app.databinding.ActivityMainBinding;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Main screen for Korg SET Reader.
 * Uses Android Storage Access Framework (SAF) for Android 14+ scoped storage compliance,
 * decodes binary files using Cp858, runs LegacyPasswordExtractor, and supports sensitive clipboard copy.
 */
public class MainActivity extends AppCompatActivity {

    private static final int MAX_FILE_BYTES = 64 * 1024 * 1024; // 64 MB safety guard
    private static final int PREVIEW_CHAR_LIMIT = 2048;

    private ActivityMainBinding binding;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private String currentPassword = "";

    private final ActivityResultLauncher<String[]> pickFileLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    processSingleFile(uri);
                }
            });

    private final ActivityResultLauncher<Uri> pickFolderLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), treeUri -> {
                if (treeUri != null) {
                    processSetFolder(treeUri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.btnPickFile.setOnClickListener(v ->
                pickFileLauncher.launch(new String[] { "*/*" })
        );

        binding.btnPickFolder.setOnClickListener(v ->
                pickFolderLauncher.launch(null)
        );

        binding.btnCopyPassword.setOnClickListener(v -> copyCurrentPassword());

        String charsetSource = Cp858Decoder.isPlatformCharsetAvailable()
                ? getString(R.string.charset_platform)
                : getString(R.string.charset_embedded);
        binding.tvCharsetInfo.setText(charsetSource);
    }

    @Override
    protected void onDestroy() {
        ioExecutor.shutdownNow();
        super.onDestroy();
    }

    private void processSingleFile(Uri uri) {
        setLoadingState(true);
        ioExecutor.execute(() -> {
            String displayName = queryDisplayName(uri);
            try {
                byte[] bytes = readAllBytes(uri);
                String cp858Text = Cp858Decoder.decode(bytes);
                String preview = Cp858Decoder.toPrintablePreview(bytes, PREVIEW_CHAR_LIMIT);
                LegacyPasswordExtractor.ExtractionResult result =
                        LegacyPasswordExtractor.extract(bytes, cp858Text);

                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showFileResult(displayName, bytes.length, preview, result);
                    }
                });
            } catch (IOException | IllegalStateException | SecurityException | IllegalArgumentException ex) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showError(ex.getMessage());
                    }
                });
            } catch (OutOfMemoryError err) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showError(getString(R.string.error_file_too_large));
                    }
                });
            }
        });
    }

    private void processSetFolder(Uri treeUri) {
        setLoadingState(true);
        ioExecutor.execute(() -> {
            try {
                DocumentFile root = DocumentFile.fromTreeUri(this, treeUri);
                if (root == null || !root.isDirectory()) {
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            showError(getString(R.string.error_invalid_folder));
                        }
                    });
                    return;
                }

                DocumentFile target = findCandidateInSet(root);
                if (target == null) {
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            showError(getString(R.string.error_no_set_files));
                        }
                    });
                    return;
                }

                byte[] bytes = readAllBytes(target.getUri());
                String cp858Text = Cp858Decoder.decode(bytes);
                String preview = Cp858Decoder.toPrintablePreview(bytes, PREVIEW_CHAR_LIMIT);
                LegacyPasswordExtractor.ExtractionResult result =
                        LegacyPasswordExtractor.extract(bytes, cp858Text);
                String rootName = root.getName() != null ? root.getName() : "SET";
                String targetName = target.getName() != null ? target.getName() : "FILE";
                String label = rootName + "/" + targetName;

                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showFileResult(label, bytes.length, preview, result);
                    }
                });
            } catch (IOException | IllegalStateException | SecurityException | IllegalArgumentException ex) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showError(ex.getMessage());
                    }
                });
            } catch (OutOfMemoryError err) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showError(getString(R.string.error_file_too_large));
                    }
                });
            }
        });
    }

    private DocumentFile findCandidateInSet(DocumentFile dir) {
        DocumentFile[] children = dir.listFiles();
        if (children == null) {
            return null;
        }
        DocumentFile firstReadable = null;
        for (DocumentFile file : children) {
            if (file != null && file.isFile() && file.getName() != null) {
                String upper = file.getName().toUpperCase(Locale.ROOT);
                if (upper.contains("GLOBAL") || upper.endsWith(".KRS") || upper.endsWith(".SET")) {
                    return file;
                }
                if (firstReadable == null) {
                    firstReadable = file;
                }
            }
        }
        return firstReadable;
    }

    private byte[] readAllBytes(Uri uri) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException(getString(R.string.error_cannot_open));
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[16 * 1024];
            int total = 0;
            int read;
            while ((read = in.read(chunk)) != -1) {
                total += read;
                if (total > MAX_FILE_BYTES) {
                    throw new IllegalStateException(getString(R.string.error_file_too_large));
                }
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        }
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIndex >= 0) {
                    return cursor.getString(nameIndex);
                }
            }
        } catch (RuntimeException ignored) {
        }
        return uri.getLastPathSegment() != null ? uri.getLastPathSegment() : "KORG_FILE";
    }

    private void setLoadingState(boolean loading) {
        binding.progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.btnPickFile.setEnabled(!loading);
        binding.btnPickFolder.setEnabled(!loading);
        if (loading) {
            binding.tvStatus.setText(R.string.status_reading);
        }
    }

    private void showFileResult(
            String fileName,
            int byteLength,
            String preview,
            LegacyPasswordExtractor.ExtractionResult result
    ) {
        setLoadingState(false);
        binding.tvFileName.setText(fileName);
        binding.tvFileSize.setText(String.format(Locale.US, "%d bytes", byteLength));
        binding.tvPreview.setText(preview);

        if (result.status == LegacyPasswordExtractor.ExtractionResult.Status.FOUND) {
            currentPassword = result.password;
            binding.tvPassword.setText(currentPassword);
            binding.btnCopyPassword.setEnabled(true);
            binding.tvStatus.setText(result.message);
        } else {
            currentPassword = "";
            binding.tvPassword.setText("—");
            binding.btnCopyPassword.setEnabled(false);
            binding.tvStatus.setText(result.message);
        }
    }

    private void showError(String message) {
        setLoadingState(false);
        currentPassword = "";
        binding.tvPassword.setText("—");
        binding.btnCopyPassword.setEnabled(false);
        binding.tvStatus.setText(message != null ? message : getString(R.string.error_generic));
    }

    private void copyCurrentPassword() {
        if (currentPassword.isEmpty()) {
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            return;
        }
        ClipData clip = ClipData.newPlainText("Korg SET Password", currentPassword);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        clipboard.setPrimaryClip(clip);
        Toast.makeText(this, R.string.password_copied, Toast.LENGTH_SHORT).show();
    }
}
