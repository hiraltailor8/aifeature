package com.example.aifeatures;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

// --- NEW IMPORTS FOR MODULE INSTALLATION ---
import com.google.android.gms.common.moduleinstall.ModuleInstall;
import com.google.android.gms.common.moduleinstall.ModuleInstallClient;
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest;
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate;
// -------------------------------------------

import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.genai.common.DownloadCallback;
import com.google.mlkit.genai.common.FeatureStatus;
import com.google.mlkit.genai.common.GenAiException;
import com.google.mlkit.genai.summarization.Summarization;
import com.google.mlkit.genai.summarization.SummarizationRequest;
import com.google.mlkit.genai.summarization.SummarizationResult;
import com.google.mlkit.genai.summarization.Summarizer;
import com.google.mlkit.genai.summarization.SummarizerOptions;
import com.google.mlkit.nl.entityextraction.DateTimeEntity;
import com.google.mlkit.nl.entityextraction.Entity;
import com.google.mlkit.nl.entityextraction.EntityAnnotation;
import com.google.mlkit.nl.entityextraction.EntityExtraction;
import com.google.mlkit.nl.entityextraction.EntityExtractor;
import com.google.mlkit.nl.entityextraction.EntityExtractorOptions;
import com.google.mlkit.nl.languageid.IdentifiedLanguage;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions;
import com.google.mlkit.nl.smartreply.SmartReply;
import com.google.mlkit.nl.smartreply.SmartReplyGenerator;
import com.google.mlkit.nl.smartreply.SmartReplySuggestion;
import com.google.mlkit.nl.smartreply.SmartReplySuggestionResult;
import com.google.mlkit.nl.smartreply.TextMessage;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "AIFeaturesApp";
    private static final String CHANNEL_ID = "ai_model_download_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final int PERMISSION_REQUEST_CODE = 100;

    private Spinner featureSpinner;
    private Spinner languageSpinner;
    private EditText inputEditText;
    private Button processButton;
    private TextView outputTextView;

    private Translator translator;
    private EntityExtractor entityExtractor;
    private SmartReplyGenerator smartReply;
    private LanguageIdentifier languageIdentifier; // Added as a field
    private Summarizer summarizer;
    private String selectedLanguageCode = "en";
    private String selectedFeature;

    private NotificationManagerCompat notificationManager;
    private NotificationCompat.Builder notificationBuilder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // 1. Initialize UI components
        featureSpinner = findViewById(R.id.spinner_feature);
        languageSpinner = findViewById(R.id.spinner_language);
        inputEditText = findViewById(R.id.et_input);
        processButton = findViewById(R.id.btn_process);
        outputTextView = findViewById(R.id.tv_output);

        selectedFeature = (String) featureSpinner.getSelectedItem();

        notificationManager = NotificationManagerCompat.from(this);
        createNotificationChannel();

        // 2. Initialize Clients (Moved here so they are ready for ModuleInstall)
        initializeClients();

        // 3. CHECK AND DOWNLOAD MODELS AUTOMATICALLY
        checkAndDownloadModels();

        // 4. Setup Listeners
        setupListeners();

        // Request notification permission for Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, PERMISSION_REQUEST_CODE);
            }
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            CharSequence name = "AI Model Downloads";
            String description = "Shows the status of AI model downloads";
            int importance = NotificationManager.IMPORTANCE_LOW;
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, name, importance);
            channel.setDescription(description);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void showDownloadNotification(String title, String content, int progress, boolean indeterminate) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        if (notificationBuilder == null) {
            notificationBuilder = new NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true);
        }

        notificationBuilder.setContentTitle(title)
                .setContentText(content)
                .setProgress(100, progress, indeterminate);

        notificationManager.notify(NOTIFICATION_ID, notificationBuilder.build());
    }

    private void updateNotification(String title, String content, boolean completed) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        if (notificationBuilder != null) {
            notificationBuilder.setContentTitle(title)
                    .setContentText(content)
                    .setProgress(0, 0, false)
                    .setOngoing(!completed);
            
            if (completed) {
                notificationBuilder.setSmallIcon(android.R.drawable.stat_sys_download_done);
            } else {
                notificationBuilder.setSmallIcon(android.R.drawable.stat_sys_download);
            }

            notificationManager.notify(NOTIFICATION_ID, notificationBuilder.build());
            
            if (completed) {
                // Keep it for a while or let the user dismiss it
                notificationBuilder.setAutoCancel(true);
                notificationManager.notify(NOTIFICATION_ID, notificationBuilder.build());
            }
        }
    }

    private void cancelNotification() {
        notificationManager.cancel(NOTIFICATION_ID);
        notificationBuilder = null;
    }

    private void initializeClients() {
        // Initialize standard ML Kit clients
        EntityExtractorOptions options = new EntityExtractorOptions.Builder(EntityExtractorOptions.ENGLISH).build();
        entityExtractor = EntityExtraction.getClient(options);

        smartReply = SmartReply.getClient();

        // Initialize Language Identifier with a lower threshold for better detection
        languageIdentifier = LanguageIdentification.getClient(
                new LanguageIdentificationOptions.Builder()
                        .setConfidenceThreshold(0.3f)
                        .build());

        // Initialize Summarizer (GenAI)
        SummarizerOptions sumOptions = SummarizerOptions.builder(this).build();
        summarizer = Summarization.getClient(sumOptions);
    }

    // --- NEW FUNCTION TO HANDLE AUTOMATIC MODEL DOWNLOADS ---
    private void checkAndDownloadModels() {
        Log.d(TAG, "Checking for AI models...");
        Toast.makeText(this, "Checking AI models...", Toast.LENGTH_SHORT).show();

        ModuleInstallClient moduleInstallClient = ModuleInstall.getClient(this);

        // Create a request for the "OptionalModuleApi" clients
        // Note: Summarizer and EntityExtractor use different mechanisms, so we handle them separately.
        ModuleInstallRequest request = ModuleInstallRequest.newBuilder()
                .addApi(smartReply)
                .addApi(languageIdentifier)
                .setListener(installStatus -> {
                    // Corrected: Use getProgressInfo() to calculate progress
                    ModuleInstallStatusUpdate.ProgressInfo progressInfo = installStatus.getProgressInfo();
                    if (progressInfo != null) {
                        long totalBytes = progressInfo.getTotalBytesToDownload();
                        if (totalBytes > 0) {
                            int progress = (int) (progressInfo.getBytesDownloaded() * 100 / totalBytes);
                            Log.d(TAG, "Downloading modules: " + progress + "%");
                            showDownloadNotification("Downloading AI Modules", "Progress: " + progress + "%", progress, false);
                        }
                    }
                })
                .build();

        // FIX 1: Use installModules which checks and installs if needed
        moduleInstallClient.installModules(request)
                .addOnSuccessListener(response -> {
                    if (response.areModulesAlreadyInstalled()) {
                        Log.d(TAG, "Standard AI models (Smart Reply, Language ID) are already installed.");
                    } else {
                        Log.d(TAG, "Models download started...");
                        Toast.makeText(this, "Downloading AI models...", Toast.LENGTH_SHORT).show();
                    }
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Failed to install AI models", e);
                    Toast.makeText(this, "Failed to download AI models.", Toast.LENGTH_LONG).show();
                    updateNotification("AI Module Download Failed", e.getMessage(), true);
                });

        // Separately handle Entity Extractor model download
        entityExtractor.downloadModelIfNeeded()
                .addOnSuccessListener(aVoid -> Log.d(TAG, "Entity Extractor model ready."))
                .addOnFailureListener(e -> Log.e(TAG, "Entity Extractor model download failed.", e));

        // Separately handle Summarizer (GenAI) model download
        // Check feature status first, then download if needed
        ListenableFuture<Integer> statusFuture = summarizer.checkFeatureStatus();
        Futures.addCallback(statusFuture, new FutureCallback<Integer>() {
            @Override
            public void onSuccess(Integer featureStatus) {
                if (featureStatus == FeatureStatus.DOWNLOADABLE) {
                    Log.d(TAG, "Summarizer model is downloadable. Model will download when first used.");
                    Toast.makeText(MainActivity.this, "Summarizer available (will download on first use)", Toast.LENGTH_SHORT).show();
                } else if (featureStatus == FeatureStatus.AVAILABLE) {
                    Log.d(TAG, "Summarizer model already available.");
                    Toast.makeText(MainActivity.this, "All AI features ready!", Toast.LENGTH_SHORT).show();
                } else if (featureStatus == FeatureStatus.DOWNLOADING) {
                    Log.d(TAG, "Summarizer model already downloading...");
                    Toast.makeText(MainActivity.this, "AI model downloading in background...", Toast.LENGTH_SHORT).show();
                } else {
                    // UNAVAILABLE
                    Log.w(TAG, "Summarizer unavailable on this device. Supported: Pixel 9+, Galaxy S25+, etc.");
                    Toast.makeText(MainActivity.this, "Note: Summarization requires compatible device (Pixel 9+, Galaxy S25+)", Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                Log.e(TAG, "Failed to check summarizer status", t);
                Toast.makeText(MainActivity.this, "Note: Summarization may not be available on this device", Toast.LENGTH_SHORT).show();
            }
        }, ContextCompat.getMainExecutor(this));
    }
    // ---------------------------------------------------------

    private void setupListeners() {
        languageSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String langName = (String) parent.getItemAtPosition(position);
                selectedLanguageCode = extractLanguageCode(langName);
                if (!selectedLanguageCode.equals("en")) {
                    downloadTranslationModel(selectedLanguageCode);
                }
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        featureSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedFeature = (String) parent.getSelectedItem();

                // Toggle language spinner visibility based on feature
                if ("Language Detection".equals(selectedFeature)) {
                    languageSpinner.setVisibility(View.GONE);
                } else {
                    languageSpinner.setVisibility(View.VISIBLE);
                }

                if (selectedFeature.equals("Translation") && !selectedLanguageCode.equals("en")) {
                    downloadTranslationModel(selectedLanguageCode);
                }
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        processButton.setOnClickListener(v -> processInput());
    }

    private void disableSummarizationFeature() {
        // Helper to visually disable the option if model fails
        // Note: Simple disabling logic, might require resetting adapter in production
        Toast.makeText(this, "Summarization unavailable (Model failed)", Toast.LENGTH_SHORT).show();
    }

    private String extractLanguageCode(String languageString) {
        int start = languageString.lastIndexOf('(');
        int end = languageString.lastIndexOf(')');
        return (start != -1 && end != -1) ? languageString.substring(start + 1, end) : "en";
    }

    private void processInput() {
        String inputText = inputEditText.getText().toString().trim();
        outputTextView.setText("Processing...");

        if (inputText.isEmpty()) {
            Toast.makeText(this, "Please enter some text.", Toast.LENGTH_SHORT).show();
            outputTextView.setText("");
            return;
        }

        long startTime = System.currentTimeMillis();

        switch (selectedFeature) {
            case "Smart Reply":
                runSmartReply(inputText, startTime);
                break;
            case "Language Detection":
                runLanguageDetection(inputText, startTime);
                break;
            case "Translation":
                runTranslation(inputText, selectedLanguageCode, startTime);
                break;
            case "Smart Reminder":
                runSmartReminder(inputText, startTime);
                break;
            case "Message Prioritization":
                runMessagePrioritization(inputText, startTime);
                break;
            case "Summarization":
                runSummarization(inputText, startTime);
                break;
            default:
                outputTextView.setText("Select an AI feature to proceed.");
        }
    }

    private void showResult(String resultText, long startTime) {
        long endTime = System.currentTimeMillis();
        long duration = endTime - startTime;
        String timeInfo = "\n\n(Time taken: " + duration + " ms)";

        // Only translate result if NOT performing Language Detection
        if (!"Language Detection".equals(selectedFeature) && !selectedLanguageCode.equals("en") && translator != null) {
            translator.translate(resultText)
                    .addOnSuccessListener(translatedText -> {
                        outputTextView.setText(translatedText + timeInfo);
                    })
                    .addOnFailureListener(e -> {
                        outputTextView.setText(resultText + timeInfo + "\n[Translation failed: " + e.getMessage() + "]");
                    });
        } else {
            outputTextView.setText(resultText + timeInfo);
        }
    }

    private void runSmartReply(String text, long startTime) {
        List<TextMessage> conversation = new ArrayList<>();
        conversation.add(TextMessage.createForLocalUser("Hi, what's up?", System.currentTimeMillis() - 120000));
        conversation.add(TextMessage.createForRemoteUser(text, System.currentTimeMillis(), "friend"));

        smartReply.suggestReplies(conversation)
                .addOnSuccessListener(result -> {
                    if (result.getStatus() == SmartReplySuggestionResult.STATUS_SUCCESS) {
                        List<SmartReplySuggestion> suggestions = result.getSuggestions();
                        if (suggestions.isEmpty()) {
                            showResult("Smart Reply: No suggestions found.", startTime);
                            return;
                        }
                        StringBuilder output = new StringBuilder("Smart Replies:\n");
                        for (SmartReplySuggestion suggestion : suggestions) {
                            output.append("- ").append(suggestion.getText()).append("\n");
                        }
                        showResult(output.toString(), startTime);
                    } else {
                        showResult("Smart Reply: Language not supported or other error.", startTime);
                    }
                })
                .addOnFailureListener(e -> showResult("Smart Reply failed: " + e.getMessage(), startTime));
    }

    private void runLanguageDetection(String text, long startTime) {
        languageIdentifier.identifyPossibleLanguages(text)
                .addOnSuccessListener(identifiedLanguages -> {
                    StringBuilder result = new StringBuilder("Language Detection Results:\n\n");
                    boolean detected = false;

                    for (IdentifiedLanguage lang : identifiedLanguages) {
                        String code = lang.getLanguageTag();
                        if (!code.equals("und")) {
                            String name = new Locale(code).getDisplayLanguage();
                            result.append("Language: ").append(name)
                                  .append(" (").append(code).append(")\n")
                                  .append("Confidence: ").append(String.format("%.2f", lang.getConfidence()))
                                  .append("\n\n");
                            detected = true;
                            // Showing only the top most likely result for clarity
                            break; 
                        }
                    }

                    if (!detected) {
                        showResult("Language Detection: Could not identify language with high enough confidence.", startTime);
                    } else {
                        showResult(result.toString().trim(), startTime);
                    }
                })
                .addOnFailureListener(e -> showResult("Language Detection failed: " + e.getMessage(), startTime));
    }

    private void downloadTranslationModel(String targetLangCode) {
        if (translator != null) {
            translator.close();
        }

        TranslatorOptions options = new TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(targetLangCode)
                .build();
        translator = Translation.getClient(options);

        // Disable button while downloading
        processButton.setEnabled(false);
        outputTextView.setText("Downloading translation model (" + targetLangCode + ")...");
        showDownloadNotification("Downloading Translation Model", "Downloading " + targetLangCode + " model...", 0, true);

        // Translator handles its own model download via downloadModelIfNeeded
        translator.downloadModelIfNeeded()
                .addOnSuccessListener(v -> {
                    Log.d(TAG, "Translation model ready: " + targetLangCode);
                    processButton.setEnabled(true);
                    outputTextView.setText("Translation model ready.");
                    updateNotification("Translation Model Ready", targetLangCode + " model downloaded successfully.", true);
                })
                .addOnFailureListener(e -> {
                    processButton.setEnabled(true);
                    Toast.makeText(this, "Trans Model download failed", Toast.LENGTH_SHORT).show();
                    Log.e(TAG, "Model download failed for " + targetLangCode, e);
                    outputTextView.setText("Translation model download failed.");
                    updateNotification("Translation Model Download Failed", e.getMessage(), true);
                });
    }

    private void runTranslation(String text, String targetLangCode, long startTime) {
        if (targetLangCode.equals("en")) {
            showResult("Translation: English to English is already " + text, startTime);
            return;
        }

        if (translator == null) {
            TranslatorOptions options = new TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(targetLangCode)
                    .build();
            translator = Translation.getClient(options);
        }

        // Wait for model download before translating to fix "model file not found" error
        processButton.setEnabled(false);
        outputTextView.setText("Ensuring translation model is ready...");
        showDownloadNotification("Preparing Translation", "Ensuring model is downloaded...", 0, true);

        translator.downloadModelIfNeeded()
                .addOnSuccessListener(v -> {
                    processButton.setEnabled(true);
                    updateNotification("Translation Model Ready", "Model is ready for use.", true);
                    translator.translate(text)
                            .addOnSuccessListener(translatedText -> showResult("Translated (" + targetLangCode + "): " + translatedText, startTime))
                            .addOnFailureListener(e -> showResult("Translation failed: " + e.getMessage(), startTime));
                })
                .addOnFailureListener(e -> {
                    processButton.setEnabled(true);
                    showResult("Translation failed: Model download failed - " + e.getMessage(), startTime);
                    updateNotification("Translation Model Error", e.getMessage(), true);
                });
    }

    private void runSmartReminder(String text, long startTime) {
        processButton.setEnabled(false);
        outputTextView.setText("Ensuring Smart Reminder model is ready...");
        showDownloadNotification("Preparing Smart Reminder", "Ensuring entity extraction model is downloaded...", 0, true);

        entityExtractor.downloadModelIfNeeded()
                .addOnSuccessListener(aVoid -> {
                    processButton.setEnabled(true);
                    updateNotification("Smart Reminder Ready", "Model is ready for use.", true);
                    entityExtractor.annotate(text)
                            .addOnSuccessListener(annotations -> {
                                if (annotations.isEmpty()) {
                                    showResult("Smart Reminder: No dates/times found.", startTime);
                                    return;
                                }
                                StringBuilder result = new StringBuilder("Found reminders:\n");
                                for (EntityAnnotation annotation : annotations) {
                                    for (Entity entity : annotation.getEntities()) {
                                        if (entity instanceof DateTimeEntity) {
                                            result.append("- ").append(annotation.getAnnotatedText()).append("\n");
                                        }
                                    }
                                }
                                showResult(result.toString(), startTime);
                            })
                            .addOnFailureListener(e -> showResult("Smart Reminder failed: " + e.getMessage(), startTime));
                })
                .addOnFailureListener(e -> {
                    processButton.setEnabled(true);
                    showResult("Smart Reminder failed: Model download failed - " + e.getMessage(), startTime);
                    updateNotification("Smart Reminder Model Error", e.getMessage(), true);
                });
    }

    private void runMessagePrioritization(String text, long startTime) {
        String lowerText = text.toLowerCase();
        String priority = (lowerText.contains("urgent") || lowerText.contains("asap")) ? "HIGH" : "LOW";
        showResult("Message Prioritization: " + priority, startTime);
    }

    private void runSummarization(String text, long startTime) {
        // Check if model is available before running inference
        ListenableFuture<Integer> statusFuture = summarizer.checkFeatureStatus();

        Futures.addCallback(statusFuture, new FutureCallback<Integer>() {
            @Override
            public void onSuccess(Integer featureStatus) {
                if (featureStatus == FeatureStatus.AVAILABLE) {
                    // Model is ready, run inference
                    performSummarization(text, startTime);
                } else if (featureStatus == FeatureStatus.DOWNLOADABLE) {
                    // Device supports it, need to download model first
                    runOnUiThread(() -> {
                        processButton.setEnabled(false);
                        outputTextView.setText("Downloading AI model... This may take a few minutes.");
                        Toast.makeText(MainActivity.this, "Downloading Gemini Nano model...", Toast.LENGTH_LONG).show();
                        showDownloadNotification("Downloading Summarization Model", "Starting download...", 0, true);
                    });

                    summarizer.downloadFeature(new DownloadCallback() {
                        @Override
                        public void onDownloadStarted(long bytesToDownload) {
                            Log.d(TAG, "Download started: " + (bytesToDownload / (1024 * 1024)) + " MB");
                            runOnUiThread(() -> {
                                outputTextView.setText("Downloading model: " + (bytesToDownload / (1024 * 1024)) + " MB total");
                                showDownloadNotification("Downloading Summarization Model", "Total size: " + (bytesToDownload / (1024 * 1024)) + " MB", 0, false);
                            });
                        }

                        @Override
                        public void onDownloadProgress(long totalBytesDownloaded) {
                            int mb = (int) (totalBytesDownloaded / (1024 * 1024));
                            runOnUiThread(() -> {
                                outputTextView.setText("Downloaded: " + mb + " MB");
                                // We don't have total bytes here easily, but we can update text
                                showDownloadNotification("Downloading Summarization Model", "Downloaded: " + mb + " MB", 0, true);
                            });
                            Log.d(TAG, "Download progress: " + mb + " MB");
                        }

                        @Override
                        public void onDownloadCompleted() {
                            Log.d(TAG, "Download completed! Running summarization...");
                            runOnUiThread(() -> {
                                processButton.setEnabled(true);
                                Toast.makeText(MainActivity.this, "Model ready! Summarizing...", Toast.LENGTH_SHORT).show();
                                updateNotification("Summarization Model Ready", "Model downloaded successfully.", true);
                                performSummarization(text, startTime);
                            });
                        }

                        @Override
                        public void onDownloadFailed(GenAiException e) {
                            Log.e(TAG, "Download failed", e);
                            runOnUiThread(() -> {
                                processButton.setEnabled(true);
                                showResult("Model download failed: " + e.getMessage() +
                                        "\n\nPlease check your internet connection and try again.", startTime);
                                updateNotification("Summarization Model Download Failed", e.getMessage(), true);
                            });
                        }
                    });
                } else if (featureStatus == FeatureStatus.DOWNLOADING) {
                    runOnUiThread(() -> {
                        showResult("AI model is currently downloading in the background. Please wait a moment and try again.", startTime);
                    });
                } else {
                    // FeatureStatus.UNAVAILABLE - device doesn't support GenAI
                    runOnUiThread(() -> {
                        String message = "Summarization Unavailable\n\n" +
                                "This feature requires:\n" +
                                "• Google AICore (Gemini Nano)\n" +
                                "• Supported device (Pixel 9+, Galaxy S25, etc.)\n" +
                                "• Android 8.0+\n\n" +
                                "Your device does not support on-device AI summarization.\n\n" +
                                "Supported devices: Pixel 9/10 series, Samsung Galaxy S25, Xiaomi 15, OnePlus 13, etc.";
                        showResult(message, startTime);
                        Log.w(TAG, "Summarization unavailable on this device. Supported devices: " +
                                "Pixel 9+, Galaxy S25, Xiaomi 15, OnePlus 13, etc.");
                    });
                }
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                Log.e(TAG, "Failed to check feature status", t);
                runOnUiThread(() -> {
                    String errorMsg = t.getMessage() != null ? t.getMessage() : "Unknown error";
                    showResult("Error checking AI model status: " + errorMsg +
                            "\n\nThis feature requires Google AICore and a compatible device.", startTime);
                });
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void performSummarization(String text, long startTime) {
        SummarizationRequest request = SummarizationRequest.builder(text).build();
        ListenableFuture<SummarizationResult> summarizationTask = summarizer.runInference(request);

        Futures.addCallback(summarizationTask, new FutureCallback<SummarizationResult>() {
            @Override
            public void onSuccess(SummarizationResult result) {
                showResult("Summary:\n" + result.getSummary(), startTime);
            }
            @Override
            public void onFailure(@NonNull Throwable t) {
                Log.e(TAG, "Summarization failed: ", t);
                showResult("Summarization failed: " + t.getMessage(), startTime);
            }
        }, ContextCompat.getMainExecutor(MainActivity.this));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (translator != null) translator.close();
        if (entityExtractor != null) entityExtractor.close();
        if (smartReply != null) smartReply.close();
        if (summarizer != null) summarizer.close();
        if (languageIdentifier != null) languageIdentifier.close();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Notification permission granted", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Notification permission denied. You won't see download progress in status bar.", Toast.LENGTH_LONG).show();
            }
        }
    }
}
