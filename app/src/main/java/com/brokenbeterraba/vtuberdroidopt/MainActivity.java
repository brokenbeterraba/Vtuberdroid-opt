package com.brokenbeterraba.vtuberdroidopt;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int REQ_STORAGE = 10;
    private static final int REQ_CAMERA = 11;
    private static final int REQ_MIC = 12;
    private static final int REQ_OVERLAY = 13;
    private static final int REQ_MODEL_JSON = 14;
    private static final int REQ_STARTUP = 15;
    private static final String ROOT_PATH = "/storage/emulated/0/vtuberdroid";
    private static final int MAX_MODELS = 200;
    private static final int MAX_SCAN_DEPTH = 7;

    private TextView status;
    private LinearLayout modelList;
    private Switch cameraSwitch;
    private Switch micSwitch;
    private Switch touchSwitch;
    private String selectedModelPath;
    private boolean overlayStarted;
    private boolean pendingOverlayStart;
    private android.content.BroadcastReceiver cameraStatusReceiver;
    private android.content.BroadcastReceiver shutdownReceiver;
    private int appliedThemeStyle;
    private String appliedLanguage;
    private final android.os.Handler loadingHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private int loadingFrame;
    private boolean loadingCamera;
    private boolean startLoadingActive;
    private ProgressDialog startProgressDialog;
    private String loadingDetail = "Preparando câmera e FaceTrack…";
    private final Runnable loadingAnimation = new Runnable() {
        @Override public void run() {
            if (!loadingCamera || status == null) return;
            String[] stones = {"◆ ◆ ◆ ◆", "◇ ◆ ◆ ◆", "◇ ◇ ◆ ◆", "◇ ◇ ◇ ◆",
                    "◇ ◇ ◇ ◇", "◆ ◇ ◇ ◇", "◆ ◆ ◇ ◇", "◆ ◆ ◆ ◇"};
            String lang = AppSettings.language(MainActivity.this);
            String label = "en".equals(lang) ? "Loading camera"
                    : "es".equals(lang) ? "Cargando cámara" : "Carregando câmera";
            String progressMessage = label + "  " + stones[loadingFrame++ % stones.length]
                    + "\n" + loadingDetail;
            status.setText(progressMessage);
            updateStartLoading(progressMessage);
            loadingHandler.postDelayed(this, 280L);
        }
    };

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(AppSettings.localizedContext(newBase));
    }

    @Override
    protected void onCreate(Bundle state) {
        ThemeHelper.apply(this);
        appliedThemeStyle = ThemeHelper.resolveStyle(this);
        appliedLanguage = AppSettings.language(this);
        super.onCreate(state);
        AppSettings.migrateStable020CameraDefault(this);
        AppSettings.migrateProfileTextureAndPointDefaults(this);
        VtuberLog.initialize(this);
        VtuberLog.i("MainActivity", "Application started; Android API="
                + Build.VERSION.SDK_INT + ", device=" + Build.MANUFACTURER + " " + Build.MODEL);
        VtuberLog.captureLogcatAsync("previous-session-startup");
        if (AppSettings.bool(this, "camera_resolution_setup_done", false)
                && AppSettings.bool(this, "tracking_profile_setup_done", false)) {
            enterMainApplication();
        } else {
            showCameraResolutionSetup();
        }
    }

    private void showCameraResolutionSetup() {
        final String[] descriptions = {
                AppSettings.text(this, "Economia de bateria\\nMenor resolução de rastreamento, captura/renderização a 15 FPS, física a 30 FPS e texturas de até 240 px."),
                AppSettings.text(this, "Desempenho\\nCaptura reduzida para buscar 60 FPS, física a 30 FPS e texturas de até 512 px. Os pontos da prévia podem ser ajustados em Avançado."),
                AppSettings.text(this, "Qualidade\\nUsa a maior resolução de câmera identificada e busca 60 FPS, mantendo o limite de textura configurado.")
        };
        final int[] selected = {1};
        String current = AppSettings.string(this, AppSettings.TRACKING_PROFILE, "performance");
        if ("battery".equals(current)) selected[0] = 0;
        else if ("quality".equals(current)) selected[0] = 2;

        android.widget.ScrollView profileScroll = new android.widget.ScrollView(this);
        profileScroll.setFillViewport(true);
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(dp(8), dp(4), dp(8), dp(4));
        profileScroll.addView(options);
        android.widget.RadioButton[] choices = new android.widget.RadioButton[descriptions.length];

        for (int i = 0; i < descriptions.length; i++) {
            final int index = i;
            android.widget.RadioButton choice = new android.widget.RadioButton(this);
            choices[i] = choice;
            choice.setText(descriptions[i]);
            choice.setTextSize(14);
            choice.setTextColor(ThemeHelper.primaryText(this));
            choice.setPadding(dp(8), dp(14), dp(8), dp(14));
            choice.setMinHeight(dp(92));
            choice.setGravity(Gravity.CENTER_VERTICAL);
            choice.setChecked(i == selected[0]);
            choice.setOnClickListener(v -> {
                selected[0] = index;
                for (int j = 0; j < choices.length; j++) choices[j].setChecked(j == index);
            });
            options.addView(choice, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            if (i < descriptions.length - 1) {
                android.view.View divider = new android.view.View(this);
                divider.setBackgroundColor(ThemeHelper.secondaryText(this));
                options.addView(divider, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
            }
        }

        AlertDialog profileDialog = new AlertDialog.Builder(this)
                .setTitle(AppSettings.text(this, "Configuração inicial — escolha um perfil"))
                .setView(profileScroll)
                .setCancelable(false)
                .setPositiveButton("OK", (dialog, which) -> {
                    String profile = selected[0] == 0 ? "battery"
                            : selected[0] == 2 ? "quality" : "performance";
                    detectCameraResolution(profile);
                })
                .create();
        profileDialog.setOnShowListener(dialog -> {
            android.view.Window window = profileDialog.getWindow();
            if (window != null) {
                int screenHeight = getResources().getDisplayMetrics().heightPixels;
                window.setLayout((int)(getResources().getDisplayMetrics().widthPixels * 0.92f),
                        (int)(screenHeight * 0.78f));
            }
        });
        profileDialog.show();
    }

    private void detectCameraResolution(String profile) {
        final android.app.ProgressDialog progress = new android.app.ProgressDialog(this);
        progress.setMessage("Identificando uma resolução eficiente para o FaceTrack…");
        progress.setCancelable(false);
        progress.show();
        new Thread(() -> {
            android.util.Size detected = CameraResolutionDetector.detect(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing()) return;
                progress.dismiss();
                android.content.SharedPreferences prefs = AppSettings.prefs(this);
                String resolution = detected == null ? null
                        : detected.getWidth() + "x" + detected.getHeight();
                if (resolution != null) {
                    prefs.edit().putString("camera_max_detected_size", resolution).apply();
                    AppSettings.applyTrackingProfile(this, profile, resolution);
                    VtuberLog.i("CameraSetup", "Selected front-camera FaceTrack input stream: " + resolution
                            + "; profile=" + profile);
                    prefs.edit().putBoolean("camera_resolution_setup_done", true)
                            .putBoolean("tracking_profile_setup_done", true).apply();
                    enterMainApplication();
                } else {
                    AppSettings.applyTrackingProfile(this, profile, null);
                    prefs.edit().putBoolean("camera_resolution_setup_done", true)
                            .putBoolean("tracking_profile_setup_done", true).apply();
                    VtuberLog.w("CameraSetup", "Could not identify a front-camera YUV stream; using the safe 640x480 FaceTrack fallback");
                    new AlertDialog.Builder(this)
                            .setTitle("Resolução da câmera não identificada")
                            .setMessage("Não foi possível identificar os tamanhos da câmera. O perfil escolhido continuará ativo e o FaceTrack usará uma entrada segura de até 640×480. Resoluções maiores não aumentam a resolução de inferência e foram limitadas para economizar processamento.")
                            .setCancelable(false)
                            .setPositiveButton("Okey", (warning, button) -> enterMainApplication())
                            .show();
                }
            });
        }, "camera-resolution-detect").start();
    }

    private void enterMainApplication() {
        buildNativeUi();
        cameraStatusReceiver = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context context, Intent intent) {
                if (status == null) return;
                String state = intent.getStringExtra("state");
                String detail = intent.getStringExtra("detail");
                String cameraMessage = "Câmera: " + (state == null ? "—" : state) + "\n"
                        + (detail == null ? "Sem detalhes" : detail);
                boolean healthyState = "OK".equals(state) || "DEGRADED".equals(state);
                boolean fullyReady = healthyState && detail != null
                        && detail.contains("JNI=pronto")
                        && detail.contains("overlay=true")
                        && detail.contains("render=true");
                if (fullyReady) {
                    loadingCamera = false;
                    loadingHandler.removeCallbacks(loadingAnimation);
                    status.setText(cameraMessage);
                    if (startLoadingActive) {
                        updateStartLoading(cameraMessage);
                        dismissStartLoading();
                    }
                } else {
                    // A camera-open or no-face/degraded state is not successful startup.
                    // Keep the modal loading UI only for an in-progress startup; later
                    // health changes must not create a new spinner on the main screen.
                    status.setText(cameraMessage);
                    if (startLoadingActive) {
                        loadingDetail = detail == null ? "Aguardando câmera e FaceTrack…" : detail;
                        if (!loadingCamera) {
                            loadingCamera = true;
                            loadingFrame = 0;
                            loadingHandler.post(loadingAnimation);
                        }
                        updateStartLoading(cameraMessage);
                    } else {
                        loadingCamera = false;
                        loadingHandler.removeCallbacks(loadingAnimation);
                    }
                }
            }
        };
        registerReceiver(cameraStatusReceiver,
                new android.content.IntentFilter("com.brokenbeterraba.vtuberdroidopt.CAMERA_STATUS"));
        refreshModels();
        requestStartupPermissions();
    }

    private void showStartLoading(String message) {
        startLoadingActive = true;
        updateStartLoading(message);
        loadingHandler.removeCallbacks(loadingAnimation);
        loadingCamera = false;
        // If camera tracking is disabled or its status callback is lost, do not
        // leave a modal spinner on screen indefinitely.
        loadingHandler.postDelayed(() -> {
            if (startLoadingActive && !AppSettings.bool(this, AppSettings.CAMERA_ENABLED, true)) {
                dismissStartLoading();
            }
        }, 8000L);
    }

    private void updateStartLoading(String message) {
        if (!startLoadingActive || isFinishing()) return;
        if (startProgressDialog == null) {
            startProgressDialog = new ProgressDialog(this);
            startProgressDialog.setTitle("Iniciando personagem flutuante");
            startProgressDialog.setIndeterminate(true);
            startProgressDialog.setCancelable(false);
            startProgressDialog.setCanceledOnTouchOutside(false);
            startProgressDialog.setMessage(message);
            startProgressDialog.show();
        } else if (startProgressDialog.isShowing()) {
            startProgressDialog.setMessage(message);
        }
    }

    private void dismissStartLoading() {
        startLoadingActive = false;
        if (startProgressDialog != null) {
            if (startProgressDialog.isShowing()) startProgressDialog.dismiss();
            startProgressDialog = null;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        int desiredTheme = ThemeHelper.resolveStyle(this);
        String desiredLanguage = AppSettings.language(this);
        if ((appliedThemeStyle != 0 && appliedThemeStyle != desiredTheme)
                || (appliedLanguage != null && !appliedLanguage.equals(desiredLanguage))) {
            appliedLanguage = desiredLanguage;
            recreate();
        }
    }

    private void buildNativeUi() {
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(ThemeHelper.background(this));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("VtuberDroid");
        title.setTextSize(29);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ThemeHelper.accent(this));
        root.addView(title);
        TextView subtitle = new TextView(this);
        subtitle.setText("by brokenbeterraba");
        subtitle.setTextSize(11);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setTextColor(ThemeHelper.secondaryText(this));
        root.addView(subtitle);

        LinearLayout navigation = new LinearLayout(this);
        navigation.setOrientation(LinearLayout.HORIZONTAL);
        Button principalTab = button("Principal");
        principalTab.setEnabled(false);
        navigation.addView(principalTab, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
        Button advanced = button("Avançada");
        advanced.setOnClickListener(v ->
                startActivity(new Intent(this, AdvancedSettingsActivity.class)));
        navigation.addView(advanced, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
        root.addView(navigation);

        Button start = button("Iniciar personagem flutuante");
        start.setOnClickListener(v -> startOverlay());
        root.addView(start);

        Button stop = button("Parar overlay e rastreamento");
        stop.setOnClickListener(v -> {
            overlayStarted = false;
            if (micSwitch != null) micSwitch.setChecked(false);
            sendService(OverlayService.ACTION_STOP);
        });
        root.addView(stop);

        cameraSwitch = new Switch(this);
        cameraSwitch.setText(AppSettings.text(this, "Câmera / FaceTrack — reinicia e verifica a sessão"));
        cameraSwitch.setTextColor(ThemeHelper.primaryText(this));
        cameraSwitch.setChecked(AppSettings.bool(this, AppSettings.CAMERA_ENABLED, true));
        cameraSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (checked && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                cameraSwitch.setChecked(false);
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                return;
            }
            sendBoolean(OverlayService.ACTION_CAMERA, checked);
        });
        root.addView(cameraSwitch);

        Button calibrate = button("Calibrar FaceTrack agora (olhar neutro por 1 segundo)");
        calibrate.setOnClickListener(v -> sendService(OverlayService.ACTION_CALIBRATE));
        root.addView(calibrate);

        Button restartCamera = button("Reiniciar câmera agora");
        restartCamera.setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                return;
            }
            sendBoolean(OverlayService.ACTION_CAMERA, true);
            if (status != null) status.setText("Câmera: REINICIANDO\nEncerrando a sessão anterior e abrindo uma nova…");
        });
        root.addView(restartCamera);

        micSwitch = new Switch(this);
        micSwitch.setText(AppSettings.text(this, "Microfone (lip sync por volume)"));
        micSwitch.setTextColor(ThemeHelper.primaryText(this));
        micSwitch.setChecked(AppSettings.bool(this, AppSettings.MIC_ENABLED, false));
        micSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (checked && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                micSwitch.setChecked(false);
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                return;
            }
            sendBoolean(OverlayService.ACTION_MIC, checked);
        });
        root.addView(micSwitch);

        touchSwitch = new Switch(this);
        touchSwitch.setText(AppSettings.text(this, "Ignorar toques (pass-through)"));
        touchSwitch.setTextColor(ThemeHelper.primaryText(this));
        touchSwitch.setOnCheckedChangeListener((b, checked) ->
                sendBoolean(OverlayService.ACTION_TOUCH, checked));
        root.addView(touchSwitch);

        TextView scaleLabel = new TextView(this);
        android.content.SharedPreferences overlayPrefs =
                getSharedPreferences("vtuberdroid_overlay", MODE_PRIVATE);
        int initialScalePercent = Math.round(overlayPrefs.getFloat("scale", 1.0f) * 100.0f);
        scaleLabel.setText("Escala do personagem: " + initialScalePercent + "%");
        scaleLabel.setTextColor(ThemeHelper.secondaryText(this));
        root.addView(scaleLabel);

        SeekBar scale = new SeekBar(this);
        scale.setMax(150);
        scale.setProgress(Math.max(0, Math.min(150, initialScalePercent - 50)));
        scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int percent = 50 + progress;
                scaleLabel.setText("Escala do personagem: " + percent + "%");
                Intent i = new Intent(MainActivity.this, OverlayService.class);
                i.setAction(OverlayService.ACTION_SCALE);
                i.putExtra(OverlayService.EXTRA_SCALE, percent / 100.0f);
                startServiceCompat(i);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        root.addView(scale);

        Button resetPosition = button("Redefinir posição e tamanho do personagem");
        resetPosition.setOnClickListener(v -> sendService(OverlayService.ACTION_RESET_POSITION));
        root.addView(resetPosition);

        Button storage = button("Abrir pasta / permissões");
        storage.setOnClickListener(v -> ensureStorageAccess());
        root.addView(storage);

        Button reload = button("Procurar modelos em /vtuberdroid");
        reload.setOnClickListener(v -> refreshModels());
        root.addView(reload);

        Button chooseJson = button("Selecionar arquivo JSON do modelo (.model3.json)");
        chooseJson.setOnClickListener(v -> chooseModelJson());
        root.addView(chooseJson);

        status = new TextView(this);
        status.setTextColor(ThemeHelper.secondaryText(this));
        status.setTextSize(13);
        status.setPadding(0, dp(10), 0, dp(10));
        root.addView(status);

        TextView modelsTitle = new TextView(this);
        modelsTitle.setText("Modelos Live2D");
        modelsTitle.setTextSize(18);
        modelsTitle.setTextColor(ThemeHelper.primaryText(this));
        root.addView(modelsTitle);

        modelList = new LinearLayout(this);
        modelList.setOrientation(LinearLayout.VERTICAL);
        root.addView(modelList);

        TextView foot = new TextView(this);
        foot.setText("Cada entrada representa um arquivo .model3.json. Texturas, motions, expressions e physics pertencem ao modelo e não aparecem como personagens separados.");
        foot.setTextSize(12);
        foot.setTextColor(ThemeHelper.secondaryText(this));
        foot.setPadding(0, dp(16), 0, dp(8));
        root.addView(foot);

        Button exit = button("Sair e encerrar todos os processos");
        exit.setOnClickListener(v -> exitApplication());
        root.addView(exit);

        setContentView(scroll);
    }

    @Override protected void onDestroy() {
        loadingCamera = false;
        startLoadingActive = false;
        loadingHandler.removeCallbacksAndMessages(null);
        if (startProgressDialog != null && startProgressDialog.isShowing()) {
            startProgressDialog.dismiss();
            startProgressDialog = null;
        }
        if (shutdownReceiver != null) {
            try { unregisterReceiver(shutdownReceiver); } catch (RuntimeException ignored) { }
            shutdownReceiver = null;
        }
        if (cameraStatusReceiver != null) {
            try { unregisterReceiver(cameraStatusReceiver); } catch (RuntimeException ignored) { }
            cameraStatusReceiver = null;
        }
        super.onDestroy();
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(AppSettings.text(this, text));
        ThemeHelper.styleButton(this, b);
        return b;
    }


    private String modelPreferenceKey(File modelFile) {
        try { return modelFile.getCanonicalPath(); }
        catch (java.io.IOException ignored) { return modelFile.getAbsolutePath(); }
    }

    private void persistSelectedModel(File modelFile) {
        selectedModelPath = modelFile.getAbsolutePath();
        getSharedPreferences("vtuberdroid_app", MODE_PRIVATE).edit()
                .putString("last_model_path", modelPreferenceKey(modelFile)).apply();
    }

    private void selectModel(File modelFile, String label) {
        persistSelectedModel(modelFile);
        status.setText("Selecionado: " + label + "\nToque em Iniciar personagem flutuante.");
        if (overlayStarted) {
            Intent change = new Intent(this, OverlayService.class);
            change.setAction(OverlayService.ACTION_MODEL);
            change.putExtra(OverlayService.EXTRA_MODEL, selectedModelPath);
            startServiceCompat(change);
        }
    }

    private void showModelMenu(View anchor, File modelFile, String label) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Selecionar este modelo").setOnMenuItemClickListener(item -> {
            selectModel(modelFile, label);
            return true;
        });
        menu.getMenu().add("Selecionar expressão facial…").setOnMenuItemClickListener(item -> {
            selectModel(modelFile, label);
            showExpressionPicker(modelFile);
            return true;
        });
        menu.getMenu().add("Cabelos / roupas / acessórios…").setOnMenuItemClickListener(item -> {
            selectModel(modelFile, label);
            showModelVariantPicker(modelFile);
            return true;
        });
        menu.getMenu().add("Selecionar animação (motion)…").setOnMenuItemClickListener(item -> {
            selectModel(modelFile, label);
            showMotionPicker(modelFile);
            return true;
        });
        menu.getMenu().add("Parar expressões").setOnMenuItemClickListener(item -> {
            sendModelAnimationCommand(OverlayService.ACTION_STOP_EXPRESSIONS, modelFile, null);
            return true;
        });
        menu.getMenu().add("Parar animações").setOnMenuItemClickListener(item -> {
            sendModelAnimationCommand(OverlayService.ACTION_STOP_MOTIONS, modelFile, null);
            return true;
        });
        menu.getMenu().add("Ver JSON, expressões, motions e physics").setOnMenuItemClickListener(item -> {
            showModelComponents(modelFile);
            return true;
        });
        menu.getMenu().add("Selecionar outro arquivo .model3.json…").setOnMenuItemClickListener(item -> {
            chooseModelJson();
            return true;
        });
        menu.getMenu().add("Copiar caminho do modelo").setOnMenuItemClickListener(item -> {
            android.content.ClipboardManager clipboard =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Model3 JSON",
                    modelFile.getAbsolutePath()));
            Toast.makeText(this, AppSettings.text(this, "Caminho copiado."), Toast.LENGTH_SHORT).show();
            return true;
        });
        menu.show();
    }

    private JSONObject readModelReferences(File modelFile) throws Exception {
        StringBuilder source = new StringBuilder();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(modelFile))) {
            String line;
            while ((line = reader.readLine()) != null) source.append(line);
        }
        JSONObject root = new JSONObject(source.toString());
        JSONObject refs = root.optJSONObject("FileReferences");
        if (refs == null) throw new IllegalArgumentException("FileReferences não existe neste JSON.");
        return refs;
    }

    private void showExpressionPicker(File modelFile) {
        try {
            ArrayList<File> expressionFiles = new ArrayList<>();
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            JSONArray declared = readModelReferences(modelFile).optJSONArray("Expressions");
            if (declared != null) {
                for (int i = 0; i < declared.length(); i++) {
                    JSONObject entry = declared.optJSONObject(i);
                    if (entry == null) continue;
                    String relative = entry.optString("File", "").trim();
                    if (relative.isEmpty()) continue;
                    addExpressionFile(new File(modelFile.getParentFile(), relative), expressionFiles, seen);
                }
            }
            // Also discover standalone Live2D expression assets used as hair,
            // clothing, ears and accessory toggles, even when model3.json omits them.
            scanExpressionFiles(modelFile.getParentFile(), expressionFiles, seen, 0);
            if (expressionFiles.isEmpty()) {
                Toast.makeText(this, AppSettings.text(this, "Nenhum arquivo .exp3.json foi encontrado neste modelo."), Toast.LENGTH_LONG).show();
                return;
            }

            ScrollView scroll = new ScrollView(this);
            LinearLayout choices = new LinearLayout(this);
            choices.setOrientation(LinearLayout.VERTICAL);
            choices.setPadding(dp(8), dp(4), dp(8), dp(4));
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("Opções do modelo — expressões / variantes")
                    .setView(scroll)
                    .setNegativeButton("Fechar", null)
                    .create();
            scroll.addView(choices);
            for (File expression : expressionFiles) {
                String parent = relativePath(modelFile.getParentFile(), expression.getParentFile());
                String display = (parent.isEmpty() ? "" : parent + " / ") + expression.getName();
                Button choice = button(display);
                choice.setSingleLine(true);
                choice.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
                choice.setMarqueeRepeatLimit(-1);
                choice.setSelected(true);
                choice.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                choice.setOnClickListener(v -> {
                    dialog.dismiss();
                    sendModelAnimationCommand(OverlayService.ACTION_EXPRESSION, modelFile,
                            expression.getAbsolutePath());
                });
                choices.addView(choice, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            Button stop = button("Parar expressões / voltar ao padrão");
            stop.setOnClickListener(v -> {
                dialog.dismiss();
                sendModelAnimationCommand(OverlayService.ACTION_STOP_EXPRESSIONS, modelFile, null);
            });
            choices.addView(stop);
            dialog.show();
        } catch (Exception error) {
            new AlertDialog.Builder(this).setTitle("Falha ao ler opções do modelo")
                    .setMessage(error.getMessage()).setPositiveButton("OK", null).show();
        }
    }

    private void showModelVariantPicker(File modelFile) {
        try {
            ArrayList<File> files = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            JSONArray declared = readModelReferences(modelFile).optJSONArray("Expressions");
            if (declared != null) {
                for (int i = 0; i < declared.length(); i++) {
                    JSONObject entry = declared.optJSONObject(i);
                    if (entry == null) continue;
                    String relative = entry.optString("File", "").trim();
                    if (!relative.isEmpty()) addExpressionFile(
                            new File(modelFile.getParentFile(), relative), files, seen);
                }
            }
            scanExpressionFiles(modelFile.getParentFile(), files, seen, 0);
            JSONArray nativeParts = readModelParts(modelFile);
            if (files.isEmpty() && nativeParts.length() == 0) {
                Toast.makeText(this, AppSettings.text(this, "Nenhuma parte Cubism ou expressão .exp3.json encontrada."), Toast.LENGTH_LONG).show();
                return;
            }

            String modelKey = modelPreferenceKey(modelFile);
            android.content.SharedPreferences prefs =
                    getSharedPreferences("vtuberdroid_variants", MODE_PRIVATE);
            Set<String> active = new HashSet<>(prefs.getStringSet(modelKey, Collections.emptySet()));
            android.content.SharedPreferences partPrefs =
                    getSharedPreferences("vtuberdroid_parts", MODE_PRIVATE);
            Set<String> hiddenParts = new HashSet<>(
                    partPrefs.getStringSet(modelKey, Collections.emptySet()));

            ScrollView scroll = new ScrollView(this);
            LinearLayout choices = new LinearLayout(this);
            choices.setOrientation(LinearLayout.VERTICAL);
            choices.setPadding(dp(8), dp(6), dp(8), dp(6));
            scroll.addView(choices);
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("Cabelos, roupas e acessórios")
                    .setView(scroll)
                    .setNegativeButton("Fechar", null)
                    .create();

            TextView note = new TextView(this);
            note.setText("As partes nativas controlam a opacidade de elementos separados no modelo. Arquivos .exp3.json continuam disponíveis como variantes por parâmetros. Nem todo modelo separa roupas e acessórios em partes independentes.");
            note.setTextSize(13);
            note.setPadding(dp(8), dp(4), dp(8), dp(10));
            choices.addView(note);

            if (nativeParts.length() > 0) {
                TextView nativeHeader = new TextView(this);
                nativeHeader.setText("Partes nativas Cubism");
                nativeHeader.setTextSize(16);
                nativeHeader.setTypeface(null, android.graphics.Typeface.BOLD);
                nativeHeader.setPadding(dp(8), dp(12), dp(8), dp(4));
                choices.addView(nativeHeader);

                for (String hiddenId : hiddenParts) {
                    sendModelPartVisibilityCommand(modelFile, hiddenId, false);
                }

                for (int i = 0; i < nativeParts.length(); i++) {
                    JSONObject part = nativeParts.optJSONObject(i);
                    if (part == null) continue;
                    String id = part.optString("Id", "").trim();
                    if (id.isEmpty()) continue;
                    String displayName = part.optString("Name", "").trim();
                    if (displayName.isEmpty()) displayName = id;

                    CheckBox toggle = new CheckBox(this);
                    toggle.setText("Ocultar " + displayName + "  [" + id + "]");
                    toggle.setTextSize(14);
                    toggle.setChecked(hiddenParts.contains(id));
                    choices.addView(toggle, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                    toggle.setOnCheckedChangeListener((button, hidden) ->
                            updateNativePartVisibility(modelFile, id, hidden));
                }

                Button showAllNative = button("Mostrar todas as partes nativas");
                showAllNative.setOnClickListener(v -> {
                    Set<String> previous = new HashSet<>(
                            partPrefs.getStringSet(modelKey, Collections.emptySet()));
                    partPrefs.edit().putStringSet(modelKey, new HashSet<>()).apply();
                    for (String id : previous) sendModelPartVisibilityCommand(modelFile, id, true);
                    dialog.dismiss();
                });
                choices.addView(showAllNative);
            }

            if (!files.isEmpty()) {
                TextView expressionHeader = new TextView(this);
                expressionHeader.setText("Variantes por expressão (.exp3.json)");
                expressionHeader.setTextSize(16);
                expressionHeader.setTypeface(null, android.graphics.Typeface.BOLD);
                expressionHeader.setPadding(dp(8), dp(12), dp(8), dp(4));
                choices.addView(expressionHeader);

                for (File expression : files) {
                    String parent = relativePath(modelFile.getParentFile(), expression.getParentFile());
                    String display = (parent.isEmpty() ? "" : parent + " / ") + expression.getName();
                    String absolute = expression.getAbsolutePath();

                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    CheckBox toggle = new CheckBox(this);
                    toggle.setText("Ativo");
                    toggle.setChecked(active.contains(absolute));
                    row.addView(toggle, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

                    LinearLayout textColumn = new LinearLayout(this);
                    textColumn.setOrientation(LinearLayout.VERTICAL);
                    TextView fileName = new TextView(this);
                    fileName.setText(display);
                    fileName.setSingleLine(true);
                    fileName.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
                    fileName.setMarqueeRepeatLimit(-1);
                    fileName.setSelected(true);
                    fileName.setFocusable(true);
                    fileName.setTextSize(14);
                    TextView parameters = new TextView(this);
                    String ids = expressionParameterSummary(expression);
                    parameters.setText(ids.isEmpty() ? "Parâmetros: não identificados" : "Parâmetros: " + ids);
                    parameters.setTextSize(11);
                    parameters.setTextColor(ThemeHelper.secondaryText(this));
                    textColumn.addView(fileName);
                    textColumn.addView(parameters);
                    row.addView(textColumn, new LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
                    choices.addView(row, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

                    toggle.setOnCheckedChangeListener((button, checked) ->
                            updateModelVariant(modelFile, expression, checked));
                }

                Button disableAll = button("Desativar todas as variantes por expressão");
                disableAll.setOnClickListener(v -> {
                    Set<String> previous = new HashSet<>(
                            prefs.getStringSet(modelKey, Collections.emptySet()));
                    prefs.edit().putStringSet(modelKey, new HashSet<>()).apply();
                    for (String path : previous) sendModelVariantCommand(modelFile, path, false);
                    dialog.dismiss();
                });
                choices.addView(disableAll);
            }
            dialog.show();
        } catch (Exception error) {
            new AlertDialog.Builder(this).setTitle("Falha ao carregar peças do modelo")
                    .setMessage(error.getMessage()).setPositiveButton("OK", null).show();
        }
    }

    private JSONArray readModelParts(File modelFile) throws Exception {
        String displayInfo = readModelReferences(modelFile).optString("DisplayInfo", "").trim();
        if (displayInfo.isEmpty()) return new JSONArray();

        File modelRoot = modelFile.getParentFile().getCanonicalFile();
        File displayFile = new File(modelRoot, displayInfo).getCanonicalFile();
        String rootPrefix = modelRoot.getCanonicalPath() + File.separator;
        if (!displayFile.getCanonicalPath().startsWith(rootPrefix)) {
            throw new SecurityException("DisplayInfo aponta para fora da pasta do modelo.");
        }
        if (!displayFile.isFile()) return new JSONArray();

        StringBuilder source = new StringBuilder();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(displayFile))) {
            String line;
            while ((line = reader.readLine()) != null) source.append(line);
        }
        JSONArray parts = new JSONObject(source.toString()).optJSONArray("Parts");
        return parts == null ? new JSONArray() : parts;
    }

    private void updateNativePartVisibility(File modelFile, String partId, boolean hidden) {
        String modelKey = modelPreferenceKey(modelFile);
        android.content.SharedPreferences prefs =
                getSharedPreferences("vtuberdroid_parts", MODE_PRIVATE);
        Set<String> hiddenParts = new HashSet<>(
                prefs.getStringSet(modelKey, Collections.emptySet()));
        if (hidden) hiddenParts.add(partId); else hiddenParts.remove(partId);
        prefs.edit().putStringSet(modelKey, hiddenParts).apply();
        sendModelPartVisibilityCommand(modelFile, partId, !hidden);
    }

    private void sendModelPartVisibilityCommand(File modelFile, String partId, boolean visible) {
        if (!modelFile.getAbsolutePath().equals(selectedModelPath)) {
            selectModel(modelFile, modelDisplayName(modelFile));
        }
        if (!overlayStarted) {
            startOverlay();
            if (!overlayStarted) return;
        }
        Intent command = new Intent(this, OverlayService.class);
        command.setAction(OverlayService.ACTION_PART_VISIBILITY);
        command.putExtra(OverlayService.EXTRA_PART_ID, partId);
        command.putExtra(OverlayService.EXTRA_ENABLED, visible);
        startServiceCompat(command);
    }

    private String expressionParameterSummary(File expressionFile) {
        try {
            StringBuilder source = new StringBuilder();
            try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(expressionFile))) {
                String line;
                while ((line = reader.readLine()) != null) source.append(line);
            }
            JSONArray parameters = new JSONObject(source.toString()).optJSONArray("Parameters");
            if (parameters == null || parameters.length() == 0) return "";
            ArrayList<String> ids = new ArrayList<>();
            for (int i = 0; i < parameters.length() && ids.size() < 8; i++) {
                JSONObject parameter = parameters.optJSONObject(i);
                if (parameter == null) continue;
                String id = parameter.optString("Id", "").trim();
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
            }
            String result = android.text.TextUtils.join(", ", ids);
            if (parameters.length() > ids.size()) result += ", …";
            return result;
        } catch (Exception ignored) {
            return "";
        }
    }

    private void updateModelVariant(File modelFile, File expression, boolean enabled) {
        String key = modelPreferenceKey(modelFile);
        String assetPath = expression.getAbsolutePath();
        android.content.SharedPreferences prefs =
                getSharedPreferences("vtuberdroid_variants", MODE_PRIVATE);
        Set<String> active = new HashSet<>(prefs.getStringSet(key, Collections.emptySet()));
        if (enabled) active.add(assetPath); else active.remove(assetPath);
        prefs.edit().putStringSet(key, active).apply();

        String conflict = findVariantParameterConflict(active);
        if (!conflict.isEmpty()) {
            Toast.makeText(this, AppSettings.text(this, "Parâmetro compartilhado: ") + conflict
                    + ". Essas peças podem se sobrepor.", Toast.LENGTH_LONG).show();
        }
        sendModelVariantCommand(modelFile, assetPath, enabled);
    }

    private String findVariantParameterConflict(Set<String> activePaths) {
        java.util.HashMap<String, String> ownerById = new java.util.HashMap<>();
        for (String path : activePaths) {
            String ids = expressionParameterSummary(new File(path));
            if (ids.isEmpty()) continue;
            for (String id : ids.replace(", …", "").split(", ")) {
                String previous = ownerById.put(id, path);
                if (previous != null && !previous.equals(path)) return id;
            }
        }
        return "";
    }

    private void sendModelVariantCommand(File modelFile, String assetPath, boolean enabled) {
        if (!modelFile.getAbsolutePath().equals(selectedModelPath)) {
            selectModel(modelFile, modelDisplayName(modelFile));
        }
        if (!overlayStarted) {
            startOverlay();
            if (!overlayStarted) return;
        }
        Intent command = new Intent(this, OverlayService.class);
        command.setAction(OverlayService.ACTION_VARIANT);
        command.putExtra(OverlayService.EXTRA_ASSET_PATH, assetPath);
        command.putExtra(OverlayService.EXTRA_ENABLED, enabled);
        startServiceCompat(command);
    }

    private void addExpressionFile(File file, List<File> out, java.util.Set<String> seen) {
        if (file == null || !file.isFile()
                || !file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".exp3.json")) return;
        try {
            String canonical = file.getCanonicalPath();
            if (seen.add(canonical) && out.size() < 200) out.add(file);
        } catch (java.io.IOException ignored) { }
    }

    private void scanExpressionFiles(File directory, List<File> out,
                                     java.util.Set<String> seen, int depth) {
        if (directory == null || depth > MAX_SCAN_DEPTH || out.size() >= 200
                || !directory.isDirectory() || directory.isHidden()) return;
        File[] children = directory.listFiles();
        if (children == null) return;
        java.util.Arrays.sort(children, Comparator.comparing(File::getName,
                String.CASE_INSENSITIVE_ORDER));
        for (File child : children) {
            if (out.size() >= 200) return;
            if (child.isFile()) {
                addExpressionFile(child, out, seen);
            } else if (child.isDirectory() && !child.isHidden()) {
                String name = child.getName().toLowerCase(java.util.Locale.ROOT);
                if (name.equals("textures") || name.equals("texture")
                        || name.equals("motions") || name.equals("motion")
                        || name.equals("physics") || name.equals("pose")
                        || name.equals("sounds") || name.equals("cache")
                        || name.equals("thumbnails")) continue;
                scanExpressionFiles(child, out, seen, depth + 1);
            }
        }
    }

    private void showMotionPicker(File modelFile) {
        try {
            JSONObject motions = readModelReferences(modelFile).optJSONObject("Motions");
            if (motions == null || motions.length() == 0) {
                Toast.makeText(this, AppSettings.text(this, "Este modelo não declara motions no model3.json."), Toast.LENGTH_LONG).show();
                return;
            }
            java.util.ArrayList<String> labels = new java.util.ArrayList<>();
            java.util.ArrayList<String> paths = new java.util.ArrayList<>();
            java.util.Iterator<String> groups = motions.keys();
            while (groups.hasNext()) {
                String group = groups.next();
                JSONArray entries = motions.optJSONArray(group);
                if (entries == null) continue;
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject entry = entries.optJSONObject(i);
                    if (entry == null) continue;
                    String file = entry.optString("File", "").trim();
                    if (file.isEmpty()) continue;
                    labels.add(group + " — " + (i + 1) + " (" + new File(file).getName() + ")");
                    paths.add(new File(modelFile.getParentFile(), file).getAbsolutePath());
                }
            }
            if (paths.isEmpty()) {
                Toast.makeText(this, AppSettings.text(this, "Nenhuma motion válida foi declarada pelo modelo."), Toast.LENGTH_LONG).show();
                return;
            }
            labels.add("Parar animação");
            new AlertDialog.Builder(this).setTitle("Animações do modelo")
                    .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                        if (which == paths.size()) {
                            sendModelAnimationCommand(OverlayService.ACTION_STOP_MOTIONS, modelFile, null);
                        } else {
                            sendModelAnimationCommand(OverlayService.ACTION_MOTION, modelFile, paths.get(which));
                        }
                    }).setNegativeButton("Cancelar", null).show();
        } catch (Exception error) {
            new AlertDialog.Builder(this).setTitle("Falha ao ler motions")
                    .setMessage(error.getMessage()).setPositiveButton("OK", null).show();
        }
    }

    private void sendModelAnimationCommand(String action, File modelFile, String assetPath) {
        if (!modelFile.getAbsolutePath().equals(selectedModelPath)) {
            selectModel(modelFile, modelDisplayName(modelFile));
        }
        String modelKey = modelPreferenceKey(modelFile) + ":face_expression";
        android.content.SharedPreferences appearance =
                getSharedPreferences("vtuberdroid_models", MODE_PRIVATE);
        if (OverlayService.ACTION_EXPRESSION.equals(action) && assetPath != null) {
            appearance.edit().putString(modelKey, assetPath).apply();
        } else if (OverlayService.ACTION_STOP_EXPRESSIONS.equals(action)) {
            appearance.edit().remove(modelKey).apply();
        }
        if (!overlayStarted) {
            startOverlay();
            if (!overlayStarted) return;
        }
        Intent command = new Intent(this, OverlayService.class);
        command.setAction(action);
        if (assetPath != null) command.putExtra(OverlayService.EXTRA_ASSET_PATH, assetPath);
        startServiceCompat(command);
    }

    private void showModelComponents(File modelFile) {
        try {
            StringBuilder source = new StringBuilder();
            try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(modelFile))) {
                String line;
                while ((line = reader.readLine()) != null) source.append(line);
            }
            JSONObject root = new JSONObject(source.toString());
            JSONObject refs = root.optJSONObject("FileReferences");
            if (refs == null) throw new IllegalArgumentException("FileReferences não existe neste JSON.");
            StringBuilder details = new StringBuilder();
            details.append("Model: ").append(modelFile.getAbsolutePath()).append("\n\n");
            appendModelRef(details, "MOC", refs.optString("Moc", ""));
            appendModelRef(details, "Physics", refs.optString("Physics", ""));
            appendModelRef(details, "Pose", refs.optString("Pose", ""));
            appendModelRef(details, "UserData", refs.optString("UserData", ""));
            JSONArray textures = refs.optJSONArray("Textures");
            if (textures != null) {
                details.append("\nTexturas:\n");
                for (int i = 0; i < textures.length(); i++) details.append(" • ").append(textures.optString(i)).append("\n");
            }
            JSONArray expressions = refs.optJSONArray("Expressions");
            if (expressions != null) {
                details.append("\nExpressões JSON:\n");
                for (int i = 0; i < expressions.length(); i++) {
                    JSONObject expression = expressions.optJSONObject(i);
                    if (expression != null) details.append(" • ")
                            .append(expression.optString("Name", "expressão"))
                            .append(" → ").append(expression.optString("File", ""))
                            .append("\n");
                }
            }
            JSONObject motions = refs.optJSONObject("Motions");
            if (motions != null) {
                details.append("\nMotions:\n");
                java.util.Iterator<String> groups = motions.keys();
                while (groups.hasNext()) {
                    String group = groups.next();
                    JSONArray entries = motions.optJSONArray(group);
                    if (entries == null) continue;
                    details.append(group).append(":\n");
                    for (int i = 0; i < entries.length(); i++) {
                        JSONObject motion = entries.optJSONObject(i);
                        if (motion != null) details.append(" • ")
                                .append(motion.optString("File", ""))
                                .append("\n");
                    }
                }
            }
            new AlertDialog.Builder(this).setTitle("Componentes do modelo")
                    .setMessage(details.toString()).setPositiveButton("Fechar", null).show();
        } catch (Exception error) {
            new AlertDialog.Builder(this).setTitle("Não foi possível ler o JSON")
                    .setMessage(error.getMessage()).setPositiveButton("OK", null).show();
        }
    }

    private void appendModelRef(StringBuilder out, String label, String value) {
        if (value != null && !value.isEmpty()) out.append(label).append(": ").append(value).append("\n");
    }

    private void chooseModelJson() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("*/*");
        pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain"});
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(pick, REQ_MODEL_JSON);
    }

    private void handleSelectedModelJson(Uri uri) {
        try {
            String path = null;
            if ("file".equalsIgnoreCase(uri.getScheme())) path = uri.getPath();
            if (path == null && android.provider.DocumentsContract.isDocumentUri(this, uri)
                    && "com.android.externalstorage.documents".equals(uri.getAuthority())) {
                String documentId = android.provider.DocumentsContract.getDocumentId(uri);
                String[] parts = documentId.split(":", 2);
                if (parts.length == 2 && "primary".equalsIgnoreCase(parts[0])) {
                    path = new File(android.os.Environment.getExternalStorageDirectory(), parts[1]).getAbsolutePath();
                }
            }
            if (path == null) {
                Toast.makeText(this, AppSettings.text(this, "Escolha o JSON no armazenamento compartilhado para manter os arquivos relativos."), Toast.LENGTH_LONG).show();
                return;
            }
            File selected = new File(path);
            if (!selected.isFile() || !selected.getName().toLowerCase().endsWith(".model3.json")) {
                Toast.makeText(this, AppSettings.text(this, "Selecione o arquivo de entrada .model3.json, não um expression/physics JSON isolado."), Toast.LENGTH_LONG).show();
                return;
            }
            persistSelectedModel(selected);
            status.setText("Modelo selecionado pelo seletor: " + selectedModelPath
                    + "\nMantenha todos os arquivos referenciados na estrutura relativa original.");
            Toast.makeText(this, AppSettings.text(this, "Arquivo model3.json selecionado."), Toast.LENGTH_SHORT).show();
        } catch (Exception error) {
            Toast.makeText(this, AppSettings.text(this, "Falha ao abrir o JSON: ") + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void exitApplication() {
        VtuberLog.i("MainActivity", "User requested full application shutdown");
        shutdownReceiver = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context context, Intent intent) {
                if (shutdownReceiver != null) {
                    try { unregisterReceiver(shutdownReceiver); } catch (RuntimeException ignored) { }
                    shutdownReceiver = null;
                }
                finishAffinity();
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        };
        IntentFilter filter = new IntentFilter("com.brokenbeterraba.vtuberdroidopt.SHUTDOWN_COMPLETE");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(shutdownReceiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(shutdownReceiver, filter);
        }
        Intent exit = new Intent(this, OverlayService.class);
        exit.setAction(OverlayService.ACTION_EXIT);
        startServiceCompat(exit);
    }

    private void requestStartupPermissions() {
        List<String> missing = new ArrayList<>();
        // Ask for camera access only when the user starts the overlay.
        if (!hasStoragePermission()) {
            missing.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            missing.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), REQ_STARTUP);
        }
    }

    private void startOverlay() {
        if (selectedModelPath == null || selectedModelPath.isEmpty()) {
            Toast.makeText(this, AppSettings.text(this, "Selecione um modelo Live2D primeiro."), Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(i, REQ_OVERLAY);
            status.setText("Permita exibir sobre outros apps e toque em iniciar novamente.");
            return;
        }
        if (!hasStoragePermission()) {
            ensureStorageAccess();
            return;
        }
        if (AppSettings.bool(this, AppSettings.CAMERA_ENABLED, true)
                && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pendingOverlayStart = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        Intent i = new Intent(this, OverlayService.class);
        i.setAction(OverlayService.ACTION_START);
        i.putExtra(OverlayService.EXTRA_MODEL, selectedModelPath);
        String startMessage = "Inicializando modelo: " + new File(selectedModelPath).getName()
                + "\nPreparando a sobreposição Live2D e o rastreamento facial…";
        status.setText(startMessage);
        showStartLoading(startMessage);
        try {
            startServiceCompat(i);
            overlayStarted = true;
            // ACTION_START opens the camera itself when the saved camera preference is enabled.
            // Do not send a second ACTION_CAMERA here: it would restart the new session twice.
        } catch (RuntimeException error) {
            dismissStartLoading();
            status.setText("Falha ao iniciar: " + error.getMessage());
            Toast.makeText(this, AppSettings.text(this, "Não foi possível iniciar o personagem flutuante."), Toast.LENGTH_LONG).show();
        }
    }

    private void sendBoolean(String action, boolean value) {
        Intent i = new Intent(this, OverlayService.class);
        i.setAction(action);
        i.putExtra(OverlayService.EXTRA_ENABLED, value);
        startServiceCompat(i);
    }

    private void sendService(String action) {
        Intent i = new Intent(this, OverlayService.class);
        i.setAction(action);
        startServiceCompat(i);
    }

    private void startServiceCompat(Intent i) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
    }

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= 23) {
            return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private void ensureStorageAccess() {
        if (Build.VERSION.SDK_INT >= 23 && !hasStoragePermission()) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
        } else {
            File dir = new File(ROOT_PATH);
            if (!dir.exists()) dir.mkdirs();
            refreshModels();
        }
    }

    private void refreshModels() {
        modelList.removeAllViews();
        if (!hasStoragePermission()) {
            status.setText("Conceda acesso ao armazenamento para ler /storage/emulated/0/vtuberdroid.");
            Button grant = button("Conceder acesso ao armazenamento");
            grant.setOnClickListener(v -> ensureStorageAccess());
            modelList.addView(grant);
            return;
        }

        File root = new File(ROOT_PATH);
        if (!root.exists()) root.mkdirs();
        VtuberLog.i("ModelScanner", "Scanning model root: " + root.getAbsolutePath());
        List<File> found = new ArrayList<>();
        scanForModels(root, found, 0);
        Collections.sort(found, Comparator.comparing(this::modelDisplayName,
                String.CASE_INSENSITIVE_ORDER));

        String savedModelPath = getSharedPreferences("vtuberdroid_app", MODE_PRIVATE)
                .getString("last_model_path", null);
        if (savedModelPath != null && !savedModelPath.isEmpty()) {
            File previous = new File(savedModelPath);
            if (previous.isFile() && previous.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".model3.json")) {
                selectedModelPath = previous.getAbsolutePath();
            } else {
                selectedModelPath = null;
            }
        }

        if (found.isEmpty()) {
            status.setText("Pasta: " + ROOT_PATH + "\nNenhum arquivo .model3.json encontrado.");
            if (selectedModelPath != null) {
                status.append("\nÚltimo modelo restaurado: " + new File(selectedModelPath).getName());
            }
            return;
        }

        status.setText("Pasta: " + ROOT_PATH + "\nModelos encontrados: " + found.size()
                + (found.size() >= MAX_MODELS ? " (limite de segurança)" : "")
                + (selectedModelPath != null ? "\nÚltimo modelo restaurado: " + new File(selectedModelPath).getName() : ""));
        for (File modelFile : found) {
            String displayName = modelDisplayName(modelFile);
            String relative = relativePath(root, modelFile.getParentFile());
            String label = relative.isEmpty() || relative.equals(displayName)
                    ? displayName : displayName + "  •  " + relative;
            LinearLayout modelRow = new LinearLayout(this);
            modelRow.setOrientation(LinearLayout.HORIZONTAL);
            Button item = button(label);
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            item.setOnClickListener(v -> selectModel(modelFile, label));
            modelRow.addView(item, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
            Button more = button("⋮");
            more.setOnClickListener(v -> showModelMenu(more, modelFile, label));
            modelRow.addView(more, new LinearLayout.LayoutParams(dp(52),
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            modelList.addView(modelRow);
        }
    }

    /**
     * A directory containing one or more model3 entry points is a model
     * package. Add only those entry points and do not descend into its
     * textures/motions/physics folders, so texture PNG files are never
     * presented as standalone avatars.
     */
    private void scanForModels(File directory, List<File> out, int depth) {
        if (directory == null || depth > MAX_SCAN_DEPTH || out.size() >= MAX_MODELS
                || !directory.isDirectory() || directory.isHidden()) return;

        File[] children = directory.listFiles();
        if (children == null) return;
        List<File> modelFiles = new ArrayList<>();
        List<File> childDirectories = new ArrayList<>();

        for (File child : children) {
            if (child.isFile() && child.getName().toLowerCase().endsWith(".model3.json")) {
                modelFiles.add(child);
            } else if (child.isDirectory() && !child.isHidden() && !isAssetDirectory(child.getName())) {
                childDirectories.add(child);
            }
        }

        if (!modelFiles.isEmpty()) {
            for (File modelFile : modelFiles) {
                if (out.size() >= MAX_MODELS) break;
                out.add(modelFile);
            }
            return;
        }

        Collections.sort(childDirectories, Comparator.comparing(File::getName,
                String.CASE_INSENSITIVE_ORDER));
        for (File childDirectory : childDirectories) {
            if (out.size() >= MAX_MODELS) return;
            scanForModels(childDirectory, out, depth + 1);
        }
    }

    private boolean isAssetDirectory(String name) {
        String value = name.toLowerCase();
        return value.equals("textures") || value.equals("texture")
                || value.equals("motions") || value.equals("motion")
                || value.equals("expressions") || value.equals("expression")
                || value.equals("physics") || value.equals("pose")
                || value.equals("sounds") || value.equals("sound")
                || value.equals("cache") || value.equals("thumbnail")
                || value.equals("thumbnails");
    }

    private String modelDisplayName(File modelFile) {
        String name = modelFile.getName();
        String suffix = ".model3.json";
        if (name.toLowerCase().endsWith(suffix)) {
            name = name.substring(0, name.length() - suffix.length());
        }
        if (name.equalsIgnoreCase("model3") || name.isEmpty()) {
            File parent = modelFile.getParentFile();
            if (parent != null) return parent.getName();
        }
        return name;
    }

    private String relativePath(File root, File directory) {
        if (directory == null) return "";
        String rootPath = root.getAbsolutePath();
        String directoryPath = directory.getAbsolutePath();
        if (directoryPath.equals(rootPath)) return "";
        if (directoryPath.startsWith(rootPath + File.separator)) {
            return directoryPath.substring(rootPath.length() + 1);
        }
        return directory.getName();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            status.setText(Settings.canDrawOverlays(this)
                    ? "Permissão de overlay concedida. Toque em iniciar."
                    : "A permissão de overlay ainda não foi concedida.");
        }
        if (requestCode == REQ_STORAGE) {
            VtuberLog.initialize(this);
            VtuberLog.i("MainActivity", "Storage permission result returned");
            refreshModels();
        }
        if (requestCode == REQ_MODEL_JSON && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            handleSelectedModelJson(data.getData());
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_STORAGE || requestCode == REQ_STARTUP) {
            VtuberLog.initialize(this);
            VtuberLog.i("MainActivity", "Startup/storage permissions returned; granted=" + granted);
            refreshModels();
            if (requestCode == REQ_STARTUP && cameraSwitch != null
                    && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                cameraSwitch.setChecked(checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                        && AppSettings.bool(this, AppSettings.CAMERA_ENABLED, true));
            }
        }
        if (requestCode == REQ_CAMERA && granted) {
            if (pendingOverlayStart) {
                pendingOverlayStart = false;
                startOverlay();
            } else if (cameraSwitch != null) {
                cameraSwitch.setChecked(true);
            }
        }
        if (requestCode == REQ_MIC && granted) micSwitch.setChecked(true);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
