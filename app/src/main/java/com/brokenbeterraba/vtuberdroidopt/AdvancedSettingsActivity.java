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

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = AppSettings.prefs(this);
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Color.rgb(248,247,250));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Configurações avançadas");
        title.setTextSize(23);
        title.setTextColor(Color.rgb(38,31,46));
        root.addView(title);
        addNote(root, "Qualidade padrão equilibrada: câmera 640 × 480 a 30 FPS, renderização a 30 FPS e física a 60 atualizações/s. Cada subsistema tem frequência independente. Reduza os valores individualmente para aparelhos modestos ou aumente conforme a capacidade do dispositivo.");

        addSpinner(root, "Câmera", new String[]{"Frontal", "Traseira"},
                AppSettings.CAMERA_FACING, new String[]{"front","back"}, "front");
        addSpinner(root, "Resolução da captura facial", new String[]{"160 × 120", "320 × 240", "640 × 480 (padrão)", "1280 × 720", "1920 × 1080"},
                AppSettings.CAMERA_SIZE, new String[]{"160x120","320x240","640x480","1280x720","1920x1080"}, "640x480");
        addSpinner(root, "FPS da câmera", new String[]{"10 FPS", "15 FPS", "24 FPS", "30 FPS (padrão)", "45 FPS", "60 FPS"},
                AppSettings.CAMERA_FPS, new String[]{"10","15","24","30","45","60"}, "30");
        addSpinner(root, "FPS do renderizador Live2D", new String[]{"12 FPS", "15 FPS", "20 FPS", "24 FPS", "30 FPS (padrão)", "45 FPS", "60 FPS"},
                AppSettings.RENDER_FPS, new String[]{"12","15","20","24","30","45","60"}, "30");
        addSpinner(root, "FPS da física Live2D", new String[]{"15 atualizações/s", "24 atualizações/s", "30 atualizações/s", "45 atualizações/s", "60 atualizações/s (padrão)", "90 atualizações/s", "120 atualizações/s"},
                AppSettings.PHYSICS_FPS, new String[]{"15","24","30","45","60","90","120"}, "60");
        addSpinner(root, "Resolução interna do personagem", new String[]{"50% (econômica)", "75%", "100% (padrão)", "125%", "150%", "200% (alta)"},
                AppSettings.RENDER_SCALE, new String[]{"50","75","100","125","150","200"}, "100");
        addSpinner(root, "Lado máximo das texturas do modelo", new String[]{"256 px", "512 px", "1024 px (padrão)", "1536 px", "2048 px"},
                AppSettings.TEXTURE_SIDE, new String[]{"256","512","1024","1536","2048"}, "1024");
        addSpinner(root, "Orçamento de memória para texturas", new String[]{"24 MB", "48 MB", "64 MB (padrão)", "80 MB", "100 MB (limite)"},
                AppSettings.TEXTURE_BUDGET, new String[]{"24","48","64","80","100"}, "64");

        addNote(root, "Sensibilidade do rastreamento facial");
        addSeek(root, "Movimento da cabeça", AppSettings.SENSITIVITY_HEAD, 50, 250, 150, "%");
        addSeek(root, "Piscar dos olhos", AppSettings.SENSITIVITY_BLINK, 50, 250, 165, "%");
        addSeek(root, "Abertura da boca", AppSettings.SENSITIVITY_MOUTH, 50, 250, 150, "%");
        addSeek(root, "Direção do olhar", AppSettings.SENSITIVITY_GAZE, 50, 250, 135, "%");
        addSeek(root, "Expressões (sobrancelhas, sorriso e olhos)", AppSettings.SENSITIVITY_EXPRESSION, 50, 250, 160, "%");
        addSeek(root, "Suavização do movimento", AppSettings.SMOOTHING, 0, 95, 40, "%");

        addSpinner(root, "Recalibração automática", new String[]{
                "Fixo — não recalibrar automaticamente",
                "A cada 2 segundos", "A cada 5 segundos",
                "A cada 10 segundos", "Somente quando perder o rosto"},
                AppSettings.RECENTER_PROFILE,
                new String[]{"fixed","2","5","10","lost"}, "lost");
        addNote(root, "Correção de piscada assimétrica");
        CheckBox eyeGeometry = new CheckBox(this);
        eyeGeometry.setText("Validar piscadas pela geometria das pálpebras");
        eyeGeometry.setTextColor(Color.DKGRAY);
        eyeGeometry.setChecked(AppSettings.bool(this, AppSettings.EYE_GEOMETRY_CORRECTION, true));
        root.addView(eyeGeometry);
        CheckBox linkBlink = new CheckBox(this);
        linkBlink.setText("Vincular os olhos quando o rosto estiver virado");
        linkBlink.setTextColor(Color.DKGRAY);
        linkBlink.setChecked(AppSettings.linkBlinkWhenTurned(this));
        root.addView(linkBlink);
        addSeek(root, "Ângulo para vincular os olhos", AppSettings.BLINK_LINK_ANGLE, 15, 45, 28, "°");

        addNote(root, "Confiança mínima do detector facial (valores maiores evitam falsos positivos, mas podem perder o rosto em luz ruim)");
        addSeek(root, "Detecção do rosto", AppSettings.FACE_DETECTION_CONFIDENCE, 30, 80, 50, "%");
        addSeek(root, "Presença do rosto", AppSettings.FACE_PRESENCE_CONFIDENCE, 30, 80, 50, "%");
        addSeek(root, "Rastreamento do rosto", AppSettings.FACE_TRACKING_CONFIDENCE, 30, 80, 50, "%");

        CheckBox headRoll = new CheckBox(this);
        headRoll.setText("Inclinar a cabeça junto com a personagem (rotação lateral)");
        headRoll.setTextColor(Color.DKGRAY);
        headRoll.setChecked(AppSettings.bool(this, AppSettings.HEAD_ROLL_ENABLED, true));
        root.addView(headRoll);

        CheckBox recenter = new CheckBox(this);
        recenter.setText("Recentrar quando o rosto sair do enquadramento");
        recenter.setTextColor(Color.DKGRAY);
        recenter.setChecked(AppSettings.bool(this, AppSettings.AUTO_RECENTER_LOST, true));
        root.addView(recenter);

        Button save = new Button(this);
        save.setText("Salvar configurações");
        save.setAllCaps(false);
        save.setOnClickListener(v -> {
            prefs.edit().putBoolean(AppSettings.AUTO_RECENTER_LOST, recenter.isChecked())
                    .putBoolean(AppSettings.HEAD_ROLL_ENABLED, headRoll.isChecked())
                    .putBoolean(AppSettings.LINK_BLINK_WHEN_TURNED, linkBlink.isChecked())
                    .putBoolean(AppSettings.EYE_GEOMETRY_CORRECTION, eyeGeometry.isChecked()).apply();
            Intent update = new Intent(this, OverlayService.class);
            update.setAction(OverlayService.ACTION_CONFIG);
            startServiceCompat(update);
            Toast.makeText(this, "Configurações salvas.", Toast.LENGTH_SHORT).show();
            finish();
        });
        root.addView(save);
        setContentView(scroll);
    }

    private void addNote(LinearLayout root, String text) {
        TextView note = new TextView(this);
        note.setText(text);
        note.setTextSize(12);
        note.setTextColor(Color.DKGRAY);
        note.setPadding(0, dp(8), 0, dp(8));
        root.addView(note);
    }

    private void addSpinner(LinearLayout root, String label, String[] labels,
                            String key, String[] values, String fallback) {
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(Color.rgb(45,40,50));
        text.setTextSize(14);
        text.setPadding(0, dp(10), 0, dp(2));
        root.addView(text);
        Spinner spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        String current = prefs.getString(key, fallback);
        int selected = 0;
        for (int i=0;i<values.length;i++) if (values[i].equals(current)) selected=i;
        spinner.setSelection(selected);
        root.addView(spinner);
        spinner.setTag(key);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            boolean first = true;
            @Override public void onItemSelected(android.widget.AdapterView<?> p, android.view.View v, int pos, long id) {
                if (!first) prefs.edit().putString(key, values[pos]).apply();
                first = false;
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
    }

    private void addSeek(LinearLayout root, String label, String key, int min, int max, int fallback, String suffix) {
        TextView value = new TextView(this);
        value.setText(label + ": " + prefs.getInt(key, fallback) + suffix);
        value.setTextColor(Color.DKGRAY);
        value.setPadding(0, dp(10), 0, 0);
        root.addView(value);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max-min);
        bar.setProgress(Math.max(0, Math.min(max-min, prefs.getInt(key, fallback)-min)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                int n=min+p;
                value.setText(label + ": " + n + suffix);
                prefs.edit().putInt(key,n).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        root.addView(bar);
    }

    private void startServiceCompat(Intent i) {
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }
    private int dp(float v) { return (int)(v*getResources().getDisplayMetrics().density+0.5f); }
}
