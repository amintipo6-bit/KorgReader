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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Main screen for Korg SET Reader.
 * Uses Android Storage Access Framework (SAF) for Android 14+ scoped storage compliance,
 * decodes binary files using Cp858, runs LegacyPasswordExtractor, and supports sensitive clipboard copy.
 */
public class MainActivity extends AppCompatActivity {

    private static final int PREVIEW_CHAR_LIMIT = 2048;

    private ActivityMainBinding binding;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private String currentPassword = "";
    private String currentFingerprint = "";
    private String currentFingerprintName = "SET_Fingerprint.ksr";
    private String pendingFingerprintJson = "";
    private int scanGeneration = 0;

    private final ActivityResultLauncher<String> createFingerprintLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), uri -> {
                if (uri != null) {
                    writeFingerprint(uri, pendingFingerprintJson);
                }
                pendingFingerprintJson = "";
            });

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
        binding.btnExportFingerprint.setOnClickListener(v -> {
            if (!currentFingerprint.isEmpty()) {
                pendingFingerprintJson = currentFingerprint;
                createFingerprintLauncher.launch(currentFingerprintName);
            }
        });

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
        final int generation = ++scanGeneration;
        currentFingerprint = "";
        currentFingerprintName = "SET_Fingerprint.ksr";
        setLoadingState(true);
        ioExecutor.execute(() -> {
            String displayName = queryDisplayName(uri);
            try {
                SetFileScanner.ScanResult scan;
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    scan = SetFileScanner.scan(input);
                }
                String preview = Cp858Decoder.toPrintablePreview(scan.previewBytes, PREVIEW_CHAR_LIMIT);
                OrgSetHeaderParser.Result orgHeader = inspectOrgSet(uri);
                String fingerprint = orgHeader != null
                        ? orgHeader.toFingerprintJson(displayName, scan.totalBytes, scan.sha256) : "";
                String fingerprintName = fingerprintFileName(displayName);
                LegacyPasswordExtractor.ExtractionResult result;
                if (orgHeader != null) {
                    result = LegacyPasswordExtractor.ExtractionResult.notFound(orgHeader.describe());
                } else if (SetFormatDetector.isMusicStudioSet(scan.previewBytes)) {
                    result = LegacyPasswordExtractor.ExtractionResult.notFound(
                            "تم التعرف على حاوية Music Studio، لكن تعذر تحليل ترويسها بأمان. لم يتم تخمين كلمة السر.");
                } else if (scan.headerComplete) {
                    String cp858Text = Cp858Decoder.decode(scan.headerBytes);
                    result = LegacyPasswordExtractor.extract(scan.headerBytes, cp858Text);
                } else {
                    result = LegacyPasswordExtractor.ExtractionResult.notFound(
                            SetFormatDetector.describe(scan.previewBytes));
                }


                String displayPreview = orgHeader != null ? orgHeader.fingerprintJson : preview;
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && generation == scanGeneration) {
                        currentFingerprint = fingerprint;
                        currentFingerprintName = fingerprintName;
                        showFileResult(displayName, scan.totalBytes, displayPreview, result);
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

    private OrgSetHeaderParser.Result inspectOrgSet(Uri uri) {
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            return OrgSetHeaderParser.inspect(input);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private void processSetFolder(Uri treeUri) {
        final int generation = ++scanGeneration;
        currentFingerprint = "";
        currentFingerprintName = "SET_Fingerprint.ksr";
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

                SetFileScanner.ScanResult scan;
                try (InputStream input = getContentResolver().openInputStream(target.getUri())) {
                    scan = SetFileScanner.scan(input);
                }
                String preview = Cp858Decoder.toPrintablePreview(scan.previewBytes, PREVIEW_CHAR_LIMIT);
                OrgSetHeaderParser.Result orgHeader = inspectOrgSet(target.getUri());
                String fingerprint = orgHeader != null
                        ? orgHeader.toFingerprintJson(target.getName(), scan.totalBytes, scan.sha256) : "";
                String fingerprintName = fingerprintFileName(target.getName());
                LegacyPasswordExtractor.ExtractionResult result;
                if (orgHeader != null) {
                    result = LegacyPasswordExtractor.ExtractionResult.notFound(orgHeader.describe());
                } else if (SetFormatDetector.isMusicStudioSet(scan.previewBytes)) {
                    result = LegacyPasswordExtractor.ExtractionResult.notFound(
                            "تم التعرف على حاوية Music Studio، لكن تعذر تحليل ترويسها بأمان. لم يتم تخمين كلمة السر.");
                } else if (scan.headerComplete) {
                    String cp858Text = Cp858Decoder.decode(scan.headerBytes);
                    result = LegacyPasswordExtractor.extract(scan.headerBytes, cp858Text);
                } else {
                    result = LegacyPasswordExtractor.ExtractionResult.notFound(
                            SetFormatDetector.describe(scan.previewBytes));
                }

                String rootName = root.getName() != null ? root.getName() : "SET";
                String targetName = target.getName() != null ? target.getName() : "FILE";
                String label = rootName + "/" + targetName;

                String displayPreview = orgHeader != null ? orgHeader.fingerprintJson : preview;
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        currentFingerprint = fingerprint;
                        currentFingerprintName = fingerprintName;
                        showFileResult(label, scan.totalBytes, displayPreview, result);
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
        binding.btnExportFingerprint.setEnabled(!loading && !currentFingerprint.isEmpty());
        if (loading) {
            binding.tvStatus.setText(R.string.status_reading);
        }
    }

    private void showFileResult(
            String fileName,
            long byteLength,
            String preview,
            LegacyPasswordExtractor.ExtractionResult result
    ) {
        setLoadingState(false);
        binding.tvFileName.setText(fileName);
        binding.tvFileSize.setText(String.format(Locale.US, "%,d bytes", byteLength));
        binding.tvPreview.setText(preview);
        binding.btnExportFingerprint.setEnabled(!currentFingerprint.isEmpty());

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
        currentFingerprint = "";
        binding.btnExportFingerprint.setEnabled(false);
        setLoadingState(false);
        currentPassword = "";
        binding.tvPassword.setText("—");
        binding.btnCopyPassword.setEnabled(false);
        binding.tvStatus.setText(message != null ? message : getString(R.string.error_generic));
    }

    private String fingerprintFileName(String sourceName) {
        String name = sourceName == null ? "SET" : sourceName;
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.isEmpty()) name = "SET";
        return name + ".ksr";
    }

    private void writeFingerprint(Uri uri, String json) {
        if (uri == null || json == null || json.isEmpty()) return;
        ioExecutor.execute(() -> {
            try (OutputStream output = getContentResolver().openOutputStream(uri, "w")) {
                if (output == null) throw new IOException("تعذر إنشاء ملف البصمة.");
                output.write(json.getBytes(StandardCharsets.UTF_8));
                output.flush();
                runOnUiThread(() -> Toast.makeText(this, R.string.fingerprint_saved,
                        Toast.LENGTH_SHORT).show());
            } catch (IOException | SecurityException ex) {
                runOnUiThread(() -> Toast.makeText(this, R.string.fingerprint_save_failed,
                        Toast.LENGTH_LONG).show());
            }
        });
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
