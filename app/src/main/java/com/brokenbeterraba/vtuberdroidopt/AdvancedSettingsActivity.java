package com.brokenbeterraba.vtuberdroidopt;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

public final class AdvancedSettingsActivity extends Activity {
    private android.content.SharedPreferences prefs;

    @Override protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(AppSettings.localizedContext(newBase));
    }

    @Override protected void onCreate(Bundle state) {
        ThemeHelper.apply(this);
        super.onCreate(state);
        prefs = AppSettings.prefs(this);
        String languageBefore = prefs.getString(AppSettings.APP_LANGUAGE, "system");
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(ThemeHelper.background(this));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText(AppSettings.text(this, "Configurações avançadas"));
        title.setTextSize(23);
        title.setTextColor(ThemeHelper.primaryText(this));
        root.addView(title);
        sectionHeader(root, "Geral");
        addNote(root, "A câmera usa a melhor saída compatível dentro do limite de entrada do FaceTrack (até 640×480). O aplicativo requer Android 9 (API 28) ou superior.");
        addSpinner(root, "Perfil de rastreamento", new String[]{
                        "Economia de bateria", "Desempenho", "Qualidade"},
                AppSettings.TRACKING_PROFILE,
                new String[]{"battery","performance","quality"}, "performance");
        addNote(root, "Economia usa 320×240 a 15 FPS; Desempenho usa 480×360 a 30 FPS na câmera e tenta renderizar a 60 FPS; Qualidade usa até 640×480 e tenta 60 FPS. O Face Landmarker não recebe mais que 640×480: resoluções 720p/2K/4K eram reduzidas e só gastavam recursos.");
        addSpinner(root, "Idioma do aplicativo", new String[]{"Automático (idioma do sistema)", "Português", "English", "Español", "Français"},
                AppSettings.APP_LANGUAGE, new String[]{"system","pt","en","es","fr"}, "system");

        addSpinner(root, "Tema do aplicativo", new String[]{"Automático do sistema", "Claro", "Escuro"},
                AppSettings.APP_THEME, new String[]{"system","light","dark"}, "system");
        sectionHeader(root, "Câmera e resolução");
        addSpinner(root, "Câmera", new String[]{"Frontal", "Traseira"},
                AppSettings.CAMERA_FACING, new String[]{"front","back"}, "front");
        String storedCameraSize = AppSettings.string(this, AppSettings.CAMERA_SIZE, "original");
        String detectedCameraSize = AppSettings.clampCameraSize(storedCameraSize);
        if (!detectedCameraSize.equals(storedCameraSize)) {
            prefs.edit().putString(AppSettings.CAMERA_SIZE, detectedCameraSize).apply();
        }
        String[] cameraSizeLabels = new String[]{"Resolução original (até 640×480)", "160 × 120",
                "320 × 240", "480 × 360", "640 × 360 (16:9)", "640 × 480 (4:3)"};
        String[] cameraSizeValues = new String[]{"original","160x120","320x240","480x360","640x360","640x480"};
        boolean customDetectedSize = !detectedCameraSize.equals("original")
                && !java.util.Arrays.asList(cameraSizeValues).contains(detectedCameraSize);
        if (customDetectedSize) {
            cameraSizeLabels = new String[]{"Tamanho limitado: " + detectedCameraSize.replace('x', '×'),
                    "Resolução original (até 640×480)", "160 × 120", "320 × 240", "480 × 360",
                    "640 × 360 (16:9)", "640 × 480 (4:3)"};
            cameraSizeValues = new String[]{detectedCameraSize,"original","160x120","320x240","480x360","640x360","640x480"};
        }
        addSpinner(root, "Resolução máxima do FaceTrack", cameraSizeLabels,
                AppSettings.CAMERA_SIZE, cameraSizeValues, "original");
        sectionHeader(root, "Gráficos e desempenho");
        addSpinner(root, "FPS da câmera", new String[]{"FPS original", "12 FPS", "15 FPS", "24 FPS", "30 FPS", "40 FPS", "50 FPS", "60 FPS"},
                AppSettings.CAMERA_FPS, new String[]{"0","12","15","24","30","40","50","60"}, "0");
        addSpinner(root, "FPS do renderizador Live2D", new String[]{"12 FPS", "15 FPS", "24 FPS", "30 FPS (padrão)", "40 FPS", "50 FPS", "60 FPS"},
                AppSettings.RENDER_FPS, new String[]{"12","15","24","30","40","50","60"}, "30");
        addSpinner(root, "FPS da física Live2D", new String[]{"12 FPS", "15 FPS (instável)", "24 FPS", "30 FPS (recomendado)", "40 FPS", "50 FPS", "60 FPS"},
                AppSettings.PHYSICS_FPS, new String[]{"12","15","24","30","40","50","60"}, "30");
        addNote(root, "Aviso: 15 FPS na física pode causar falhas ou instabilidade em alguns modelos Live2D. Prefira 30 FPS.");
        sectionHeader(root, "Modelo e memória");
        addSpinner(root, "Resolução máxima das texturas (4096 preserva texturas Live2D originais)", new String[]{"240 px (economia)", "512 px", "1024 px", "2048 px", "4096 px (original)"},
                AppSettings.TEXTURE_SIDE, new String[]{"240","512","1024","2048","4096"}, "2048");
        prefs.edit().putString(AppSettings.TEXTURE_BUDGET,
                String.valueOf(AppSettings.textureBudget(this))).apply();
        addSpinner(root, "Orçamento de memória de texturas", new String[]{"32 MB", "64 MB (padrão)", "80 MB", "100 MB"},
                AppSettings.TEXTURE_BUDGET, new String[]{"32","64","80","100"}, "64");

        sectionHeader(root, "Sensibilidade e FaceTrack");
        addSeek(root, "Movimento da cabeça (esquerda/direita)", AppSettings.SENSITIVITY_HEAD, 50, 250, 150, "%");
        addSeek(root, "Inclinação da cabeça (cima/baixo)", AppSettings.SENSITIVITY_PITCH, 50, 300, 175, "%");
        addSeek(root, "Piscar dos olhos", AppSettings.SENSITIVITY_BLINK, 50, 250, 100, "%");
        addSeek(root, "Abertura máxima dos olhos (0 = sem limite)", AppSettings.MAX_EYE_OPEN, 0, 100, 0, "%");
        addSeek(root, "Abertura da boca", AppSettings.SENSITIVITY_MOUTH, 50, 250, 150, "%");
        addSeek(root, "Direção do olhar", AppSettings.SENSITIVITY_GAZE, 50, 250, 135, "%");
        addSeek(root, "Expressões (sobrancelhas, sorriso e olhos)", AppSettings.SENSITIVITY_EXPRESSION, 50, 250, 160, "%");
        addSeek(root, "Suavização do movimento", AppSettings.SMOOTHING, 0, 95, 40, "%");
        addNote(root, "Lip sync pelo microfone (independente da câmera)");
        addSeek(root, "Sensibilidade do microfone", AppSettings.MIC_LIPSYNC_SENSITIVITY, 50, 300, 100, "%");
        addSeek(root, "Filtro de ruído do microfone", AppSettings.MIC_NOISE_GATE, 0, 30, 8, "‰");

        sectionHeader(root, "Calibração e detecção facial");
        addSpinner(root, "Recalibração automática", new String[]{
                "Fixo — não recalibrar automaticamente",
                "A cada 2 segundos", "A cada 5 segundos",
                "A cada 10 segundos", "Somente quando perder o rosto"},
                AppSettings.RECENTER_PROFILE,
                new String[]{"fixed","2","5","10","lost"}, "lost");
        CheckBox linkBlink = new CheckBox(this);
        linkBlink.setText("Vincular os olhos quando o rosto estiver virado");
        linkBlink.setTextColor(ThemeHelper.secondaryText(this));
        linkBlink.setChecked(AppSettings.linkBlinkWhenTurned(this));
        root.addView(linkBlink);
        addSeek(root, "Ângulo para vincular os olhos", AppSettings.BLINK_LINK_ANGLE, 15, 45, 28, "°");

        addNote(root, "Confiança mínima do detector facial (valores maiores evitam falsos positivos, mas podem perder o rosto em luz ruim)");
        addSeek(root, "Detecção do rosto", AppSettings.FACE_DETECTION_CONFIDENCE, 20, 80, 40, "%");
        addSeek(root, "Presença do rosto", AppSettings.FACE_PRESENCE_CONFIDENCE, 20, 80, 40, "%");
        addSeek(root, "Rastreamento do rosto", AppSettings.FACE_TRACKING_CONFIDENCE, 20, 80, 35, "%");

        CheckBox headRoll = new CheckBox(this);
        headRoll.setText("Inclinar a cabeça junto com a personagem (rotação lateral)");
        headRoll.setTextColor(ThemeHelper.secondaryText(this));
        headRoll.setChecked(AppSettings.bool(this, AppSettings.HEAD_ROLL_ENABLED, true));
        root.addView(headRoll);

        CheckBox recenter = new CheckBox(this);
        recenter.setText("Recentrar quando o rosto sair do enquadramento");
        recenter.setTextColor(ThemeHelper.secondaryText(this));
        recenter.setChecked(AppSettings.bool(this, AppSettings.AUTO_RECENTER_LOST, true));
        root.addView(recenter);

        addNote(root, "O modelo facial continua calculando a malha completa de 478 pontos para preservar olhos, boca, sobrancelhas e orientação da cabeça. Este ajuste controla somente quantos pontos são desenhados na pré-visualização de diagnóstico; não reduz a inferência interna do MediaPipe.");
        addSeek(root, "Quantidade de pontos faciais na prévia (32–478)", AppSettings.MAX_TRACKING_LANDMARKS,
                32, 478, AppSettings.maxTrackingLandmarks(this), " pontos");

        sectionHeader(root, "Controles do modelo");
        addNote(root, "Ajuste fino e compatibilidade de modelos");
        Button tuning = new Button(this);
        tuning.setText(AppSettings.text(this, "Ajuste fino do rastreamento (ganho, zona morta, inversão)"));
        ThemeHelper.styleButton(this, tuning);
        tuning.setOnClickListener(v -> startActivity(new Intent(this, TuningActivity.class)));
        root.addView(tuning);

        Button modelControls = new Button(this);
        modelControls.setText(AppSettings.text(this, "Controles do modelo (roupas, acessórios, partes e parâmetros)"));
        ThemeHelper.styleButton(this, modelControls);
        modelControls.setOnClickListener(v -> startActivity(new Intent(this, ModelControlsActivity.class)));
        root.addView(modelControls);

        sectionHeader(root, "Diagnóstico e ferramentas");
        addNote(root, "Ferramentas de diagnóstico");
        Button preview = new Button(this);
        preview.setText(AppSettings.text(this, "Pré-visualização e pontos do FaceTrack"));
        ThemeHelper.styleButton(this, preview);
        preview.setOnClickListener(v -> {
            if (android.os.Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 701);
                Toast.makeText(this, AppSettings.text(this, "Conceda a câmera e abra o diagnóstico novamente."), Toast.LENGTH_LONG).show();
                return;
            }
            Intent camera = new Intent(this, OverlayService.class);
            camera.setAction(OverlayService.ACTION_CAMERA);
            camera.putExtra(OverlayService.EXTRA_ENABLED, true);
            startServiceCompat(camera);
            startActivity(new Intent(this, FaceTrackDiagnosticsActivity.class));
        });
        root.addView(preview);

        Button adbTools = new Button(this);
        adbTools.setText(AppSettings.text(this, "Depuração ADB / olhar por toque"));
        ThemeHelper.styleButton(this, adbTools);
        adbTools.setOnClickListener(v -> startActivity(new Intent(this, TouchDebugActivity.class)));
        root.addView(adbTools);

        Button exportLogs = new Button(this);
        exportLogs.setText(AppSettings.text(this, "Salvar diagnóstico e logs"));
        ThemeHelper.styleButton(this, exportLogs);
        exportLogs.setOnClickListener(v -> {
            VtuberLog.i("AdvancedSettings", "User requested diagnostic export");
            VtuberLog.captureLogcatAsync("manual-export");
            Toast.makeText(this, AppSettings.text(this, "Logs em: ") + VtuberLog.getLogDirectoryPath(), Toast.LENGTH_LONG).show();
        });
        root.addView(exportLogs);
        CheckBox touchGaze = new CheckBox(this);
        touchGaze.setText("Olhar acompanha onde toco na tela (ADB opcional)");
        touchGaze.setTextColor(ThemeHelper.secondaryText(this));
        android.content.SharedPreferences touchPreferences = getSharedPreferences("vtuberdroid_touch", MODE_PRIVATE);
        touchGaze.setChecked(touchPreferences.getBoolean("gaze_enabled", false));
        root.addView(touchGaze);

        CheckBox logsEnabled = new CheckBox(this);
        logsEnabled.setText("Ativar gravação persistente de logs e diagnósticos");
        logsEnabled.setTextColor(ThemeHelper.secondaryText(this));
        logsEnabled.setChecked(prefs.getBoolean("logs_enabled", true));
        root.addView(logsEnabled);

        Button save = new Button(this);
        save.setText(AppSettings.text(this, "Salvar configurações"));
        ThemeHelper.styleButton(this, save);
        save.setOnClickListener(v -> {
            prefs.edit().putBoolean(AppSettings.AUTO_RECENTER_LOST, recenter.isChecked())
                    .putBoolean(AppSettings.HEAD_ROLL_ENABLED, headRoll.isChecked())
                    .putBoolean(AppSettings.LINK_BLINK_WHEN_TURNED, linkBlink.isChecked())
                    .putBoolean("logs_enabled", logsEnabled.isChecked())
                    .apply();
            touchPreferences.edit().putBoolean("gaze_enabled", touchGaze.isChecked()).apply();
            Intent gazeIntent = new Intent(OverlayService.ACTION_TOUCH_GAZE_ENABLED);
            gazeIntent.setPackage(getPackageName());
            gazeIntent.putExtra(OverlayService.EXTRA_ENABLED, touchGaze.isChecked());
            sendBroadcast(gazeIntent);
            Intent update = new Intent(this, OverlayService.class);
            update.setAction(OverlayService.ACTION_CONFIG);
            startServiceCompat(update);
            Toast.makeText(this, AppSettings.text(this, "Configurações salvas."), Toast.LENGTH_SHORT).show();
            if (!languageBefore.equals(AppSettings.string(this, AppSettings.APP_LANGUAGE, "system"))) recreate();
            finish();
        });
        root.addView(save);
        setContentView(scroll);
    }


    private void sectionHeader(LinearLayout root, String title) {
        TextView header = new TextView(this);
        header.setText(AppSettings.text(this, title));
        header.setTextColor(ThemeHelper.primaryText(this));
        header.setTextSize(16);
        header.setTypeface(null, android.graphics.Typeface.BOLD);
        header.setPadding(0, dp(20), 0, dp(8));
        root.addView(header);
        android.view.View divider = new android.view.View(this);
        divider.setBackgroundColor(ThemeHelper.secondaryText(this));
        root.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
    }

    private void addNote(LinearLayout root, String text) {
        TextView note = new TextView(this);
        note.setText(AppSettings.text(this, text));
        note.setTextSize(12);
        note.setTextColor(ThemeHelper.secondaryText(this));
        note.setPadding(0, dp(8), 0, dp(8));
        root.addView(note);
    }

    private void addSpinner(LinearLayout root, String label, String[] labels,
                            String key, String[] values, String fallback) {
        TextView text = new TextView(this);
        text.setText(AppSettings.text(this, label));
        text.setTextColor(ThemeHelper.primaryText(this));
        text.setTextSize(14);
        text.setPadding(0, dp(10), 0, dp(2));
        root.addView(text);
        Spinner spinner = new Spinner(this);
        String[] localizedLabels = new String[labels.length];
        for (int i = 0; i < labels.length; i++) localizedLabels[i] = AppSettings.text(this, labels[i]);
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, localizedLabels));
        String current = prefs.getString(key, fallback);
        int selected = 0;
        for (int i=0;i<values.length;i++) if (values[i].equals(current)) selected=i;
        spinner.setSelection(selected);
        root.addView(spinner);
        spinner.setTag(key);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            boolean first = true;
            @Override public void onItemSelected(android.widget.AdapterView<?> p, android.view.View v, int pos, long id) {
                if (!first) {
                    if (AppSettings.TRACKING_PROFILE.equals(key)) {
                        String detected = prefs.getString("camera_max_detected_size", "1920x1080");
                        AppSettings.applyTrackingProfile(AdvancedSettingsActivity.this, values[pos], detected);
                    } else {
                        prefs.edit().putString(key, values[pos]).apply();
                    }
                    notifyConfigChanged();
                }
                first = false;
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
    }

    private void addSeek(LinearLayout root, String label, String key, int min, int max, int fallback, String suffix) {
        TextView value = new TextView(this);
        value.setText(AppSettings.text(this, label) + ": " + prefs.getInt(key, fallback) + suffix);
        value.setTextColor(ThemeHelper.secondaryText(this));
        value.setPadding(0, dp(10), 0, 0);
        root.addView(value);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max-min);
        bar.setProgress(Math.max(0, Math.min(max-min, prefs.getInt(key, fallback)-min)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                int n=min+p;
                value.setText(AppSettings.text(AdvancedSettingsActivity.this, label) + ": " + n + suffix);
                prefs.edit().putInt(key,n).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { notifyConfigChanged(); }
        });
        root.addView(bar);
    }

    private void notifyConfigChanged() {
        Intent update = new Intent(this, OverlayService.class);
        update.setAction(OverlayService.ACTION_CONFIG);
        startServiceCompat(update);
    }

    private void startServiceCompat(Intent i) {
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }
    private int dp(float v) { return (int)(v*getResources().getDisplayMetrics().density+0.5f); }
}
