package com.simpleweb.affaldsguidedanmark;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabel;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.io.File;

public class PhotoSearchFragment extends Fragment {
    private static final String TAG = "PhotoSearch";
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService matchingExecutor = Executors.newSingleThreadExecutor();
    // Accessed only by matchingExecutor; reused across photo attempts.
    private List<RecognitionEntry> recognitionIndex;
    private boolean recognitionUseEnglish;
    private static final class RecognitionEntry {
        final String displayName;
        final List<String> names = new ArrayList<>();
        RecognitionEntry(TrashDB.TrashItem item, boolean english) {
            displayName = item.getDisplayProduct(english);
            for (String name : item.getRecognitionNames()) names.add(normalize(name));
        }
    }
    private final ExecutorService onlineExecutor = Executors.newFixedThreadPool(2);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int generation;
    private boolean viewActive;
    private Analysis activeAnalysis;

    private static final class Analysis {
        final int generation;
        final Bitmap image;
        final long startedAt = android.os.SystemClock.elapsedRealtime();
        boolean localStarted, onlineDone, complete;
        List<PhotoCandidate> localMatches;
        Analysis(int generation, Bitmap image) {
            this.generation = generation;
            this.image = image;
        }
    }

    private PhotoSelectionView photoSelection;
    private LinearLayout candidatesContainer;
    private TextView hint;
    private View loadingIndicator;
    private TextView resultsHeading;
    private Button analyzeSelection;
    private Button replacePhotoButton;
    private Bitmap bitmap;
    private Uri pendingCameraUri;
    private final ActivityResultLauncher<PickVisualMediaRequest> pickReplacementPhoto =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) loadReplacementPhoto(uri);
            });
    private final ActivityResultLauncher<Uri> takeReplacementPhoto =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (Boolean.TRUE.equals(success) && pendingCameraUri != null)
                    loadReplacementPhoto(pendingCameraUri);
            });
    private boolean recordedSelection;
    private TrashDB trashDB;
    private final ImageLabeler labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS);
    private final TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                                                   @Nullable Bundle state) {
        View root = inflater.inflate(R.layout.fragment_photo_search, parent, false);
        viewActive = true;
        trashDB = new TrashDB(requireContext().getResources());
        recognitionUseEnglish = LanguageManager.usesNonDanishContent(requireContext());
        recognitionIndex = null;
        photoSelection = root.findViewById(R.id.photoSelection);
        candidatesContainer = root.findViewById(R.id.photoCandidates);
        hint = root.findViewById(R.id.photoHint);
        loadingIndicator = root.findViewById(R.id.photoLoading);
        String loadingText = InfoPageText.get(requireContext(), "photosearchview.001");
        ((TextView) root.findViewById(R.id.photoLoadingText)).setText(loadingText);
        root.findViewById(R.id.photoLoadingSpinner).setContentDescription(loadingText);
        resultsHeading = root.findViewById(R.id.photoResultsHeading);
        analyzeSelection = root.findViewById(R.id.analyzeSelection);
        replacePhotoButton = root.findViewById(R.id.replacePhotoButton);
        photoSelection.setOnSelectionChangedListener(hasSelection -> {
            analyzeSelection.setVisibility(hasSelection ? View.VISIBLE : View.GONE);
        });
        ((TextView) root.findViewById(R.id.photoTitle)).setText(InfoPageText.get(requireContext(), "photosearchview.005"));
        hint.setText(InfoPageText.get(requireContext(), "photo.objectSelectionHint"));
        resultsHeading.setText(InfoPageText.get(requireContext(), "photosearchview.003"));
        analyzeSelection.setText(InfoPageText.get(requireContext(), "photo.analyzeSelection"));
        boolean fromCamera = getArguments() != null
                && "camera".equals(getArguments().getString("photoSource"));
        replacePhotoButton.setText(InfoPageText.get(requireContext(),
                fromCamera ? "photo.takeAnother" : "photo.chooseAnother"));
        replacePhotoButton.setOnClickListener(view -> {
            if (fromCamera) openCameraForReplacement();
            else pickReplacementPhoto.launch(new PickVisualMediaRequest.Builder()
                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                    .build());
        });
        analyzeSelection.setOnClickListener(view -> {
            Bitmap cropped = photoSelection.selectedBitmap();
            if (cropped == null) {
                hint.setText(InfoPageText.get(requireContext(), "photo.objectSelectionHint"));
            } else {
                analyze(cropped);
            }
        });
        setBusy(true);
        String uriValue = getArguments() == null ? null : getArguments().getString("photoUri");
        if (uriValue == null) {
            showFailure();
        } else {
            final int request = generation;
            imageExecutor.execute(() -> decodeImage(Uri.parse(uriValue), request));
        }
        return root;
    }

    private void decodeImage(Uri uri, int request) {
        try {
            // ImageDecoder applies image orientation and samples before allocating a full-size bitmap.
            ImageDecoder.Source source = ImageDecoder.createSource(requireContext().getContentResolver(), uri);
            Bitmap decoded = ImageDecoder.decodeBitmap(source, (decoder, info, input) -> {
                int width = info.getSize().getWidth(), height = info.getSize().getHeight();
                int sample = 1;
                while (Math.max(width / sample, height / sample) > 2048) sample *= 2;
                decoder.setTargetSampleSize(sample);
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
            if (isAdded()) requireActivity().runOnUiThread(() -> {
                if (!viewActive || request != generation) return;
                bitmap = decoded;
                photoSelection.setBitmap(decoded);
                candidatesContainer.removeAllViews();
                resultsHeading.setVisibility(View.GONE);
                hint.setText(InfoPageText.get(requireContext(), "photo.objectSelectionHint"));
                hint.setVisibility(View.VISIBLE);
                analyze(decoded);
            });
        } catch (Exception error) {
            Log.e(TAG, "Could not decode selected image", error);
            handler.post(() -> {
                if (viewActive && isAdded() && request == generation) showFailure();
            });
        }
    }

    private boolean isCurrent(Analysis analysis) {
        return viewActive && isAdded() && activeAnalysis == analysis
                && generation == analysis.generation && !analysis.complete;
    }

    private void finish(Analysis analysis, List<PhotoCandidate> matches) {
        logTiming(analysis, "result_ready");
        if (!isCurrent(analysis)) return;
        analysis.complete = true;
        handler.removeCallbacksAndMessages(analysis);
        showAnalysisResults(matches);
    }

    private void analyze(Bitmap image) {
        if (activeAnalysis != null) handler.removeCallbacksAndMessages(activeAnalysis);
        Analysis analysis = new Analysis(++generation, image);
        activeAnalysis = analysis;
        setBusy(true);
        candidatesContainer.removeAllViews();
        resultsHeading.setVisibility(View.GONE);
        hint.setVisibility(View.GONE);
        startLocal(analysis);
        handler.postAtTime(() -> {
            if (!isCurrent(analysis)) return;
            analysis.onlineDone = true;
            startLocal(analysis);
            if (analysis.localMatches != null) finish(analysis, analysis.localMatches);
        }, analysis, android.os.SystemClock.uptimeMillis() + 10000);
        onlineExecutor.execute(() -> {
            List<String> evidence;
            try {
                evidence = OnlinePhotoRecognition.recognize(image);
            } catch (Exception error) {
                Log.w(TAG, "Online photo recognition unavailable", error);
                evidence = Collections.emptyList();
            }
            logTiming(analysis, "online_response");
            final List<String> result = evidence;
            submitMatching(() -> {
                List<PhotoCandidate> matches = rankCandidatesFromEvidence(result, 0.65, true);
                logTiming(analysis, "online_matching_finished");
                handler.post(() -> {
                    if (!isCurrent(analysis) || analysis.onlineDone) return;
                    analysis.onlineDone = true;
                    if (!matches.isEmpty()) {
                        finish(analysis, matches);
                    } else {
                        startLocal(analysis);
                        if (analysis.localMatches != null) finish(analysis, analysis.localMatches);
                    }
                });
            });
        });
    }

    private void startLocal(Analysis analysis) {
        if (!isCurrent(analysis) || analysis.localStarted) return;
        analysis.localStarted = true;
        InputImage input = InputImage.fromBitmap(analysis.image, 0);
        Task<List<ImageLabel>> labels = labeler.process(input);
        Task<Text> text = recognizer.process(input);
        Tasks.whenAllComplete(labels, text).addOnCompleteListener(done -> {
            if (!isCurrent(analysis)) return;
            List<ImageLabel> labelValues = labels.isSuccessful() ? labels.getResult() : Collections.emptyList();
            Text textValue = text.isSuccessful() ? text.getResult() : null;
            logTiming(analysis, "local_models_finished");
            submitMatching(() -> {
                List<PhotoCandidate> matches = rankCandidates(labelValues, textValue);
                List<ImageLabel> confidentLabels = new ArrayList<>();
                for (ImageLabel label : labelValues) {
                    if (label.getConfidence() >= 0.85f) confidentLabels.add(label);
                }
                List<PhotoCandidate> strong = rankCandidates(confidentLabels, textValue);
                boolean confident = !strong.isEmpty() && strong.get(0).score >= 0.90
                        && (strong.size() == 1 || strong.get(0).score - strong.get(1).score >= 0.12);
                logTiming(analysis, "local_matching_finished");
                handler.post(() -> {
                    if (!isCurrent(analysis)) return;
                    analysis.localMatches = matches;
                    if (confident) finish(analysis, strong);
                    else if (analysis.onlineDone) finish(analysis, matches);
                });
            });
        });
    }

    private void submitMatching(Runnable work) {
        try {
            matchingExecutor.execute(work);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // An in-flight network response may arrive after the fragment is destroyed.
        }
    }

    private static void logTiming(Analysis analysis, String stage) {
        if (BuildConfig.DEBUG) Log.d(TAG, stage + " generation=" + analysis.generation
                + " elapsed_ms=" + (android.os.SystemClock.elapsedRealtime() - analysis.startedAt));
    }

    private void showAnalysisResults(List<PhotoCandidate> matches) {
        setBusy(false);
        analyzeSelection.setVisibility(View.GONE);
        if (matches.isEmpty()) {
            hint.setVisibility(View.VISIBLE);
            hint.setText(InfoPageText.get(requireContext(), "photosearchview.002") + "\n"
                    + InfoPageText.get(requireContext(), "photosearchview.007"));
        } else {
            hint.setText(InfoPageText.get(requireContext(), "photo.objectSelectionHint"));
            hint.setVisibility(View.VISIBLE);
            resultsHeading.setVisibility(View.VISIBLE);
            showCandidates(matches);
        }
    }

    private List<PhotoCandidate> rankCandidates(List<ImageLabel> labels, Text recognizedText) {
        List<String> evidence = new ArrayList<>();
        if (recognizedText != null) {
            for (Text.TextBlock block : recognizedText.getTextBlocks()) {
                for (Text.Line line : block.getLines()) {
                    String value = normalize(line.getText());
                    if (value.length() >= 3) evidence.add(value);
                }
            }
        }
        for (ImageLabel label : labels) {
            if (label.getConfidence() >= 0.20f) {
                String value = normalize(label.getText());
                if (value.length() >= 4) {
                    evidence.add(value);
                    evidence.addAll(labelAliases(value));
                }
            }
        }
        return rankCandidatesFromEvidence(evidence, 0.70);
    }

    private List<PhotoCandidate> rankCandidatesFromEvidence(List<String> evidence, double threshold) {
        return rankCandidatesFromEvidence(evidence, threshold, false);
    }

    private List<PhotoCandidate> rankCandidatesFromEvidence(List<String> evidence, double threshold, boolean online) {
        if (evidence.isEmpty() || trashDB.trashItems == null) return Collections.emptyList();
        List<PhotoCandidate> results = new ArrayList<>();
        if (recognitionIndex == null) {
            recognitionIndex = new ArrayList<>();
            for (TrashDB.TrashItem item : trashDB.trashItems) {
                if (item.product != null && item.sorting != null && !item.sorting.isEmpty())
                    recognitionIndex.add(new RecognitionEntry(item, recognitionUseEnglish));
            }
        }
        List<String> normalizedEvidence = new ArrayList<>();
        for (String phrase : evidence) {
            String normalized = normalize(phrase);
            if (!normalized.isEmpty() && !normalizedEvidence.contains(normalized)) normalizedEvidence.add(normalized);
        }
        for (RecognitionEntry entry : recognitionIndex) {
            double best = 0;
            for (String normalized : normalizedEvidence) {
                for (String candidate : entry.names) {
                    double score = online ? onlineMatch(normalized, candidate) : match(normalized, candidate);
                    best = Math.max(best, score);
                }
            }
            if (best >= threshold) results.add(new PhotoCandidate(entry.displayName, best));
        }
        results.sort((a, b) -> Double.compare(b.score, a.score));
        List<PhotoCandidate> distinct = new ArrayList<>();
        for (PhotoCandidate item : results) {
            if (distinct.size() >= 3 || (!distinct.isEmpty() && item.score < distinct.get(0).score - 0.15)) break;
            if (distinct.stream().noneMatch(other -> other.name.equalsIgnoreCase(item.name))) distinct.add(item);
        }
        return distinct;
    }

    private static String normalize(String text) {
        if (text == null) return "";
        return java.text.Normalizer.normalize(text.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFKC)
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private static double match(String evidence, String product) {
        if (evidence.isEmpty() || product.isEmpty()) return 0;
        if (evidence.equals(product)) return 1;
        if (evidence.length() >= 5 && product.contains(evidence))
            return evidence.contains(" ") ? 0.82 : 0.62;
        if (product.length() >= 5 && evidence.contains(product)) return 0.88;
        String[] words = evidence.split(" ");
        if (words.length >= 2) {
            int shared = 0;
            for (String word : words) if (word.length() >= 4 && product.contains(word)) shared++;
            if (shared >= 2 && shared == words.length) return 0.72;
        }
        return 0;
    }

    private static double onlineMatch(String evidence, String product) {
        if (evidence.length() < 3 || product.length() < 2) return 0;
        if (evidence.equals(product)) return 1;
        if (evidence.contains(product) && product.length() >= 4) return 0.92;
        if (product.contains(evidence) && evidence.length() >= 4) return 0.84;
        java.util.Set<String> evidenceWords = new java.util.HashSet<>(java.util.Arrays.asList(evidence.split(" ")));
        java.util.Set<String> productWords = new java.util.HashSet<>(java.util.Arrays.asList(product.split(" ")));
        evidenceWords.retainAll(productWords);
        if (evidenceWords.isEmpty()) return 0;
        int maxWords = Math.max(evidence.split(" ").length, product.split(" ").length);
        return 0.58 + 0.25 * evidenceWords.size() / maxWords;
    }

    private static List<String> labelAliases(String label) {
        switch (label) {
            case "cellular telephone":
            case "mobile device": return java.util.Arrays.asList("mobile phone", "smartphone");
            case "carton": return java.util.Arrays.asList("cardboard box", "drink carton");
            case "tin": return Collections.singletonList("tin can");
            case "computer keyboard": return Collections.singletonList("keyboard");
            case "lightbulb": return Collections.singletonList("light bulb");
            default: return Collections.emptyList();
        }
    }

    private void showCandidates(List<PhotoCandidate> matches) {
        boolean useEnglish = LanguageManager.usesNonDanishContent(requireContext());
        String municipality = SavedMunicipalityManager.getSavedMunicipalityName(requireContext());
        for (PhotoCandidate candidate : matches) {
            LinearLayout row = new LinearLayout(requireContext());
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(6), dp(12), dp(6));
            row.setMinimumHeight(dp(52));
            row.setBackgroundResource(R.drawable.search_group_background);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = dp(4);
            ImageView pictogram = new ImageView(requireContext());
            pictogram.setLayoutParams(new LinearLayout.LayoutParams(dp(32), dp(32)));
            pictogram.setScaleType(ImageView.ScaleType.FIT_CENTER);
            GradientDrawable roundedPictogram = new GradientDrawable();
            roundedPictogram.setColor(0xFFFFFFFF);
            roundedPictogram.setCornerRadius(dp(8));
            pictogram.setBackground(roundedPictogram);
            pictogram.setClipToOutline(true);
            trashDB.searchProductJson(candidate.name, useEnglish, municipality, sorting -> {
                if (!sorting.isEmpty()) {
                    String category = sorting.keySet().iterator().next();
                    pictogram.setImageResource(TrashDB.getImageResourceForKey(category, useEnglish));
                }
            });
            TextView name = new TextView(requireContext());
            name.setText(candidate.name);
            name.setTextColor(getResources().getColor(R.color.text_color, null));
            name.setTextSize(16);
            name.setPadding(dp(12), 0, 0, 0);
            row.addView(pictogram);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.setOnClickListener(view -> {
                if (!recordedSelection) {
                    AchievementStore.get(requireContext()).recordPhotoSearch();
                    recordedSelection = true;
                }
                Bundle args = new Bundle();
                args.putString("initialQuery", candidate.name);
                Navigation.findNavController(view).navigate(R.id.search_trash_fragment, args);
            });
            candidatesContainer.addView(row, rowParams);
        }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void loadReplacementPhoto(Uri uri) {
        generation++;
        if (activeAnalysis != null) handler.removeCallbacksAndMessages(activeAnalysis);
        activeAnalysis = null;
        setBusy(true);
        final int request = generation;
        imageExecutor.execute(() -> decodeImage(uri, request));
    }

    private void openCameraForReplacement() {
        try {
            File directory = new File(requireContext().getCacheDir(), "photo_search");
            if (!directory.exists() && !directory.mkdirs()) throw new java.io.IOException("Cannot create camera directory");
            File image = File.createTempFile("capture_", ".jpg", directory);
            pendingCameraUri = FileProvider.getUriForFile(requireContext(),
                    requireContext().getPackageName() + ".fileprovider", image);
            takeReplacementPhoto.launch(pendingCameraUri);
        } catch (Exception error) {
            Log.e(TAG, "Could not open camera", error);
            Toast.makeText(requireContext(), InfoPageText.get(requireContext(), "photosearchview.008"), Toast.LENGTH_LONG).show();
        }
    }

    private void setBusy(boolean busy) {
        loadingIndicator.setVisibility(busy ? View.VISIBLE : View.GONE);
        photoSelection.setEnabled(!busy);
        analyzeSelection.setEnabled(!busy);
        replacePhotoButton.setEnabled(!busy);
    }
    private void showFailure() {
        setBusy(false);
        hint.setVisibility(View.VISIBLE);
        hint.setText(InfoPageText.get(requireContext(), "photosearchview.008"));
    }

    @Override public void onDestroyView() {
        viewActive = false;
        generation++;
        handler.removeCallbacksAndMessages(null);
        activeAnalysis = null;
        super.onDestroyView();
        bitmap = null;
    }

    @Override public void onDestroy() {
        super.onDestroy();
        labeler.close();
        recognizer.close();
        imageExecutor.shutdownNow();
        onlineExecutor.shutdownNow();
        matchingExecutor.shutdownNow();
    }

    private static class PhotoCandidate {
        final String name;
        final double score;
        PhotoCandidate(String name, double score) { this.name = name; this.score = score; }
    }
}
