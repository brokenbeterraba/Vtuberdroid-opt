package com.brokenbeterraba.vtuberdroidopt;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lists the parts and parameters of the last model the engine loaded and lets
 * the user force a part's opacity or a parameter's value (outfits, accessories,
 * hidden layers). Works for any Cubism 3/4/5 model, not only ones with
 * expression files. Overrides are saved per model by the engine and by this screen.
 */
public final class ModelControlsActivity extends Activity {
    private static final String TAG = "ModelControls";
    private static final int MAX_ROWS_PER_GROUP = 120;
    private static final int PARAMETER_STEPS = 1000;

    private static final class ParameterInfo {
        final String id;
        final float min;
        final float max;
        final float def;

        ParameterInfo(String id, float min, float max, float def) {
            this.id = id;
            this.min = min;
            this.max = max;
            this.def = def;
        }
    }

    private final List<String> partIds = new ArrayList<>();
    private final List<ParameterInfo> parameters = new ArrayList<>();
    private final Map<String, String> displayNames = new HashMap<>();
    private final Map<String, String> parameterGroupIds = new HashMap<>();
    private final Map<String, String> groupNames = new HashMap<>();
    private final OverrideFile overrides = new OverrideFile();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable saveTask = this::persist;
    private String modelKey = "";
    private String modelName = "";
    private String filter = "";
    private LinearLayout list;
    private TextView status;

    @Override protected void onCreate(Bundle state) {
        ThemeHelper.apply(this);
        super.onCreate(state);
        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(ThemeHelper.background(this));

        TextView title = new TextView(this);
        title.setText(AppSettings.text(this, "Controles do modelo"));
        title.setTextSize(23);
        title.setTextColor(ThemeHelper.primaryText(this));
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(12);
        status.setTextColor(ThemeHelper.secondaryText(this));
        status.setPadding(0, dp(8), 0, dp(8));
        root.addView(status);

        EditText search = new EditText(this);
        search.setHint(AppSettings.text(this, "Buscar parte ou parâmetro"));
        search.setSingleLine(true);
        search.setTextColor(ThemeHelper.primaryText(this));
        search.setHintTextColor(ThemeHelper.mutedText(this));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                filter = s.toString().trim().toLowerCase(Locale.ROOT);
                render();
            }
        });
        root.addView(search);

        Button reset = new Button(this);
        reset.setText(AppSettings.text(this, "Remover todos os ajustes deste modelo"));
        ThemeHelper.styleButton(this, reset);
        reset.setOnClickListener(v -> {
            overrides.clear();
            EngineTuning.clearOverrides();
            persist();
            render();
        });
        root.addView(reset);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        loadInfo();
        render();
    }

    @Override protected void onPause() {
        super.onPause();
        persist();
    }

    private void loadInfo() {
        File info = new File(EngineTuning.stateDirectory(this), "model-info.json");
        if (!info.isFile()) return;
        try {
            JSONObject json = new JSONObject(readText(info));
            modelKey = json.optString("model_key", "");
            modelName = json.optString("model", "");
            loadDisplayNames();
            JSONArray parts = json.optJSONArray("parts");
            if (parts != null) {
                for (int i = 0; i < parts.length(); i++) partIds.add(parts.getString(i));
            }
            JSONArray params = json.optJSONArray("parameters");
            if (params != null) {
                for (int i = 0; i < params.length(); i++) {
                    JSONObject item = params.getJSONObject(i);
                    parameters.add(new ParameterInfo(item.getString("id"),
                            (float) item.optDouble("min", 0), (float) item.optDouble("max", 1),
                            (float) item.optDouble("default", 0)));
                }
            }
            File saved = overridesFile();
            if (saved != null && saved.isFile()) {
                OverrideFile parsed = OverrideFile.parse(readText(saved));
                overrides.parts.putAll(parsed.parts);
                overrides.parameters.putAll(parsed.parameters);
            }
        } catch (Exception error) {
            Log.w(TAG, "Could not read model-info.json", error);
            partIds.clear();
            parameters.clear();
        }
    }

    private void render() {
        list.removeAllViews();
        if (partIds.isEmpty() && parameters.isEmpty()) {
            status.setText(AppSettings.text(this, "Nenhum modelo foi carregado ainda. Abra o avatar uma vez e volte aqui."));
            return;
        }
        String shortName = modelName.substring(modelName.lastIndexOf('/') + 1);
        status.setText("Modelo: " + shortName + ". Marque um item para forçar o valor; as mudanças "
                + "valem em tempo real e ficam salvas para este modelo.");

        int shownParts = 0;
        int totalParts = 0;
        addHeader("Partes (roupas, acessórios, camadas)");
        for (String id : partIds) {
            if (!matches(id)) continue;
            totalParts++;
            if (shownParts < MAX_ROWS_PER_GROUP) {
                addPartRow(id);
                shownParts++;
            }
        }
        if (totalParts > shownParts) addHeader("Mostrando " + shownParts + " de " + totalParts + " partes; refine a busca.");

        Map<String, List<ParameterInfo>> groupedParameters = new LinkedHashMap<>();
        List<ParameterInfo> ungroupedParameters = new ArrayList<>();
        for (ParameterInfo info : parameters) {
            if (!matches(info.id) || info.max <= info.min) continue;
            String groupId = parameterGroupIds.get(info.id);
            if (groupId == null || groupId.isEmpty()) {
                ungroupedParameters.add(info);
            } else {
                groupedParameters.computeIfAbsent(groupId, ignored -> new ArrayList<>()).add(info);
            }
        }
        int shownParams = 0;
        int totalParams = ungroupedParameters.size();
        for (List<ParameterInfo> group : groupedParameters.values()) totalParams += group.size();
        if (groupedParameters.isEmpty()) addHeader("Parâmetros");
        for (Map.Entry<String, List<ParameterInfo>> entry : groupedParameters.entrySet()) {
            if (shownParams >= MAX_ROWS_PER_GROUP) break;
            String groupName = groupNames.get(entry.getKey());
            addHeader(groupName == null || groupName.isEmpty() ? entry.getKey() : groupName);
            for (ParameterInfo info : entry.getValue()) {
                if (shownParams >= MAX_ROWS_PER_GROUP) break;
                addParameterRow(info);
                shownParams++;
            }
        }
        if (!ungroupedParameters.isEmpty() && shownParams < MAX_ROWS_PER_GROUP) {
            addHeader(groupedParameters.isEmpty() ? "Parâmetros" : "Outros parâmetros");
            for (ParameterInfo info : ungroupedParameters) {
                if (shownParams >= MAX_ROWS_PER_GROUP) break;
                addParameterRow(info);
                shownParams++;
            }
        }
        if (totalParams > shownParams) addHeader("Mostrando " + shownParams + " de " + totalParams + " parâmetros; refine a busca.");
    }

    private boolean matches(String id) {
        if (filter.isEmpty()) return true;
        String technicalId = id.toLowerCase(Locale.ROOT);
        String displayName = displayNames.get(id);
        String groupId = parameterGroupIds.get(id);
        String groupName = groupId == null ? null : groupNames.get(groupId);
        return technicalId.contains(filter)
                || (displayName != null && displayName.toLowerCase(Locale.ROOT).contains(filter))
                || (groupName != null && groupName.toLowerCase(Locale.ROOT).contains(filter));
    }

    private String displayName(String id) {
        String name = displayNames.get(id);
        return name == null || name.trim().isEmpty() ? id : name + "  [" + id + "]";
    }

    /**
     * Cubism's optional DisplayInfo file carries artist-facing names for parts
     * and parameters. Keep raw IDs as a fallback because some models omit it.
     */
    private void loadDisplayNames() {
        displayNames.clear();
        try {
            File modelFile = new File(modelName).getCanonicalFile();
            if (!modelFile.isFile()) return;
            JSONObject modelJson = new JSONObject(readText(modelFile));
            JSONObject refs = modelJson.optJSONObject("FileReferences");
            if (refs == null) return;
            String displayInfo = refs.optString("DisplayInfo", "");
            if (displayInfo.isEmpty()) return;
            File modelDirectory = modelFile.getParentFile();
            if (modelDirectory == null) return;
            String root = modelDirectory.getCanonicalPath() + File.separator;
            File displayFile = new File(modelDirectory, displayInfo).getCanonicalFile();
            if (!displayFile.getPath().startsWith(root) || !displayFile.isFile()) return;
            JSONObject metadata = new JSONObject(readText(displayFile));
            addDisplayNames(metadata.optJSONArray("Parts"));
            JSONArray groups = metadata.optJSONArray("ParameterGroups");
            if (groups != null) {
                for (int i = 0; i < groups.length(); i++) {
                    JSONObject group = groups.optJSONObject(i);
                    if (group == null) continue;
                    String id = group.optString("Id", "");
                    String name = group.optString("Name", "");
                    if (!id.isEmpty() && !name.isEmpty()) groupNames.put(id, name);
                }
            }
            addParameterDisplayInfo(metadata.optJSONArray("Parameters"));
        } catch (Exception error) {
            Log.i(TAG, "DisplayInfo unavailable; showing Cubism IDs", error);
        }
    }

    private void addParameterDisplayInfo(JSONArray entries) {
        if (entries == null) return;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject item = entries.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("Id", "");
            String name = item.optString("Name", "");
            String groupId = item.optString("GroupId", "");
            if (!id.isEmpty() && !name.isEmpty()) displayNames.put(id, name);
            if (!id.isEmpty() && !groupId.isEmpty()) parameterGroupIds.put(id, groupId);
        }
    }

    private void addDisplayNames(JSONArray entries) {
        if (entries == null) return;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject item = entries.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("Id", "");
            String name = item.optString("Name", "");
            if (!id.isEmpty() && !name.isEmpty()) displayNames.put(id, name);
        }
    }

    private void addHeader(String text) {
        TextView header = new TextView(this);
        header.setText(text);
        header.setTextSize(15);
        header.setTextColor(ThemeHelper.primaryText(this));
        header.setPadding(0, dp(16), 0, dp(4));
        list.addView(header);
    }

    private void addPartRow(String id) {
        Float saved = overrides.parts.get(id);
        CheckBox box = new CheckBox(this);
        box.setTextColor(ThemeHelper.secondaryText(this));
        SeekBar bar = new SeekBar(this);
        bar.setMax(100);
        bar.setProgress(Math.round((saved != null ? saved : 1f) * 100f));
        box.setChecked(saved != null);
        box.setText(partLabel(displayName(id), saved != null, bar.getProgress()));
        Runnable apply = () -> {
            boolean on = box.isChecked();
            float value = bar.getProgress() / 100f;
            box.setText(partLabel(displayName(id), on, bar.getProgress()));
            if (on) overrides.parts.put(id, value); else overrides.parts.remove(id);
            EngineTuning.setPartOpacity(id, value, on);
            scheduleSave();
        };
        box.setOnCheckedChangeListener((button, checked) -> apply.run());
        bar.setOnSeekBarChangeListener(new SeekListener((progress, fromUser) -> {
            if (!fromUser) return;
            if (!box.isChecked()) box.setChecked(true); else apply.run();
        }));
        list.addView(box);
        list.addView(bar);
    }

    private static String partLabel(String label, boolean on, int percent) {
        return on ? label + "  (" + percent + "%)" : label;
    }

    private void addParameterRow(ParameterInfo info) {
        Float saved = overrides.parameters.get(info.id);
        CheckBox box = new CheckBox(this);
        box.setTextColor(ThemeHelper.secondaryText(this));
        SeekBar bar = new SeekBar(this);
        bar.setMax(PARAMETER_STEPS);
        float start = saved != null ? saved : info.def;
        bar.setProgress(toProgress(info, start));
        box.setChecked(saved != null);
        box.setText(parameterLabel(info, saved != null, start));
        Runnable apply = () -> {
            boolean on = box.isChecked();
            float value = toValue(info, bar.getProgress());
            box.setText(parameterLabel(info, on, value));
            if (on) overrides.parameters.put(info.id, value); else overrides.parameters.remove(info.id);
            EngineTuning.setParameterOverride(info.id, value, on);
            scheduleSave();
        };
        box.setOnCheckedChangeListener((button, checked) -> apply.run());
        bar.setOnSeekBarChangeListener(new SeekListener((progress, fromUser) -> {
            if (!fromUser) return;
            if (!box.isChecked()) box.setChecked(true); else apply.run();
        }));
        list.addView(box);
        list.addView(bar);
    }

    private String parameterLabel(ParameterInfo info, boolean on, float value) {
        String label = displayName(info.id);
        return on ? label + String.format(Locale.US, "  (%.2f)", value)
                : label + String.format(Locale.US, "  [%.2f … %.2f]", info.min, info.max);
    }

    private static int toProgress(ParameterInfo info, float value) {
        float fraction = (value - info.min) / (info.max - info.min);
        return Math.max(0, Math.min(PARAMETER_STEPS, Math.round(fraction * PARAMETER_STEPS)));
    }

    private static float toValue(ParameterInfo info, int progress) {
        return info.min + (info.max - info.min) * progress / (float) PARAMETER_STEPS;
    }

    private void scheduleSave() {
        handler.removeCallbacks(saveTask);
        handler.postDelayed(saveTask, 400);
    }

    private File overridesFile() {
        if (!modelKey.matches("[A-Za-z0-9_-]{1,64}")) return null;
        return new File(EngineTuning.stateDirectory(this), "overrides-" + modelKey + ".txt");
    }

    private void persist() {
        handler.removeCallbacks(saveTask);
        File target = overridesFile();
        if (target == null) return;
        File temporary = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temporary)) {
            out.write(overrides.serialize().getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            Log.w(TAG, "Could not save overrides", error);
            return;
        }
        if (!temporary.renameTo(target)) {
            target.delete();
            if (!temporary.renameTo(target)) Log.w(TAG, "Could not replace the overrides file");
        }
    }

    private static String readText(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
