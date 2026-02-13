package com.example.aifeatures;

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
import androidx.core.content.ContextCompat;

// --- NEW IMPORTS FOR MODULE INSTALLATION ---
import com.google.android.gms.common.moduleinstall.ModuleInstall;
import com.google.android.gms.common.moduleinstall.ModuleInstallClient;
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest;
import com.google.android.gms.common.api.OptionalModuleApi;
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
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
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

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "AIFeaturesApp";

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

        // 2. Initialize Clients (Moved here so they are ready for ModuleInstall)
        initializeClients();

        // 3. CHECK AND DOWNLOAD MODELS AUTOMATICALLY
        checkAndDownloadModels();

        // 4. Setup Listeners
        setupListeners();
    }

    private void initializeClients() {
        // Initialize standard ML Kit clients
        EntityExtractorOptions options = new EntityExtractorOptions.Builder(EntityExtractorOptions.ENGLISH).build();
        entityExtractor = EntityExtraction.getClient(options);

        smartReply = SmartReply.getClient();

        languageIdentifier = LanguageIdentification.getClient();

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

        if (!selectedLanguageCode.equals("en") && translator != null) {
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
        languageIdentifier.identifyLanguage(text)
                .addOnSuccessListener(languageCode -> {
                    String result = languageCode.equals("und") ? "Could not identify language." : "Language Detection: " + languageCode;
                    showResult(result, startTime);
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

        // Translator handles its own model download via downloadModelIfNeeded
        translator.downloadModelIfNeeded()
                .addOnSuccessListener(v -> Log.d(TAG, "Translation model ready: " + targetLangCode))
                .addOnFailureListener(e -> {
                    Toast.makeText(this, "Trans Model download failed", Toast.LENGTH_SHORT).show();
                    Log.e(TAG, "Model download failed for " + targetLangCode, e);
                });
    }

    private void runTranslation(String text, String targetLangCode, long startTime) {
        if (targetLangCode.equals("en")) {
            showResult("Translation: English to English is already " + text, startTime);
            return;
        }
        if (translator == null) {
            downloadTranslationModel(targetLangCode);
            showResult("Model was not ready. Attempting download...", startTime);
            return;
        }

        translator.translate(text)
                .addOnSuccessListener(translatedText -> showResult("Translated (" + targetLangCode + "): " + translatedText, startTime))
                .addOnFailureListener(e -> showResult("Translation failed: " + e.getMessage(), startTime));
    }

    private void runSmartReminder(String text, long startTime) {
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
                        outputTextView.setText("Downloading AI model... This may take a few minutes.");
                        Toast.makeText(MainActivity.this, "Downloading Gemini Nano model...", Toast.LENGTH_LONG).show();
                    });

                    summarizer.downloadFeature(new DownloadCallback() {
                        @Override
                        public void onDownloadStarted(long bytesToDownload) {
                            Log.d(TAG, "Download started: " + (bytesToDownload / (1024 * 1024)) + " MB");
                            runOnUiThread(() -> outputTextView.setText("Downloading model: " + (bytesToDownload / (1024 * 1024)) + " MB total"));
                        }

                        @Override
                        public void onDownloadProgress(long totalBytesDownloaded) {
                            int mb = (int) (totalBytesDownloaded / (1024 * 1024));
                            runOnUiThread(() -> outputTextView.setText("Downloaded: " + mb + " MB"));
                            Log.d(TAG, "Download progress: " + mb + " MB");
                        }

                        @Override
                        public void onDownloadCompleted() {
                            Log.d(TAG, "Download completed! Running summarization...");
                            runOnUiThread(() -> {
                                Toast.makeText(MainActivity.this, "Model ready! Summarizing...", Toast.LENGTH_SHORT).show();
                                performSummarization(text, startTime);
                            });
                        }

                        @Override
                        public void onDownloadFailed(GenAiException e) {
                            Log.e(TAG, "Download failed", e);
                            runOnUiThread(() -> {
                                showResult("Model download failed: " + e.getMessage() +
                                        "\n\nPlease check your internet connection and try again.", startTime);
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
}