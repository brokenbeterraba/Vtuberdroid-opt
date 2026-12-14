package com.brokenbeterraba.vtuberdroidopt;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.IntConsumer;

/** Per-channel face tuning: gains, dead zone and inversion, applied live. */
public final class TuningActivity extends Activity {
    private final ChannelTuning[] current = new ChannelTuning[TuningSettings.CHANNEL_COUNT];

    @Override protected void onCreate(Bundle state) {
        ThemeHelper.apply(this);
        super.onCreate(state);
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(ThemeHelper.background(this));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Ajuste fino do rastreamento");
        title.setTextSize(23);
        title.setTextColor(ThemeHelper.primaryText(this));
        root.addView(title);
        addNote(root, "Estes ajustes se somam às sensibilidades das configurações avançadas e valem em tempo real. "
                + "Ganho 100% não altera nada. A zona morta ignora movimentos pequenos (tremor). "
                + "Se um lado estiver trocado (por exemplo, a cabeça vira para o lado errado), use Inverter.");

        for (int channel = 0; channel < TuningSettings.CHANNEL_COUNT; channel++) {
            current[channel] = TuningSettings.load(this, channel);
            addChannel(root, channel);
        }

        Button reset = new Button(this);
        reset.setText("Restaurar todos os ajustes");
        ThemeHelper.styleButton(this, reset);
        reset.setOnClickListener(v -> {
            TuningSettings.resetAll(this);
            for (int channel = 0; channel < TuningSettings.CHANNEL_COUNT; channel++) {
                EngineTuning.setChannel(channel, ChannelTuning.defaults());
            }
            Toast.makeText(this, AppSettings.text(this, "Ajustes restaurados."), Toast.LENGTH_SHORT).show();
            recreate();
        });
        root.addView(reset);
        setContentView(scroll);
    }

    private void addChannel(LinearLayout root, int channel) {
        TextView header = new TextView(this);
        header.setText(TuningSettings.CHANNEL_LABELS[channel]);
        header.setTextSize(16);
        header.setTextColor(ThemeHelper.primaryText(this));
        header.setPadding(0, dp(18), 0, 0);
        root.addView(header);

        ChannelTuning start = current[channel];
        addSeek(root, "Ganho (valores positivos)", 0, ChannelTuning.GAIN_MAX_PERCENT,
                start.positivePercent, value -> update(channel, current[channel].withPositive(value)));
        if (TuningSettings.hasNegativeSide(channel)) {
            addSeek(root, "Ganho (valores negativos)", 0, ChannelTuning.GAIN_MAX_PERCENT,
                    start.negativePercent, value -> update(channel, current[channel].withNegative(value)));
        }
        addSeek(root, "Zona morta", 0, ChannelTuning.DEAD_ZONE_MAX_PERCENT,
                start.deadZonePercent, value -> update(channel, current[channel].withDeadZone(value)));

        CheckBox invert = new CheckBox(this);
        invert.setText("Inverter direção");
        invert.setTextColor(ThemeHelper.secondaryText(this));
        invert.setChecked(start.invert);
        invert.setOnCheckedChangeListener((button, checked) ->
                update(channel, current[channel].withInvert(checked)));
        root.addView(invert);
    }

    private void update(int channel, ChannelTuning tuning) {
        current[channel] = tuning;
        TuningSettings.save(this, channel, tuning);
        EngineTuning.setChannel(channel, tuning);
    }

    private void addSeek(LinearLayout root, String label, int min, int max, int initial, IntConsumer onChange) {
        TextView value = new TextView(this);
        value.setText(label + ": " + initial + "%");
        value.setTextColor(ThemeHelper.secondaryText(this));
        value.setPadding(0, dp(6), 0, 0);
        root.addView(value);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(Math.max(0, Math.min(max - min, initial - min)));
        bar.setOnSeekBarChangeListener(new SeekListener((progress, fromUser) -> {
            value.setText(label + ": " + (min + progress) + "%");
            if (fromUser) onChange.accept(min + progress);
        }));
        root.addView(bar);
    }

    private void addNote(LinearLayout root, String text) {
        TextView note = new TextView(this);
        note.setText(text);
        note.setTextSize(12);
        note.setTextColor(ThemeHelper.secondaryText(this));
        note.setPadding(0, dp(8), 0, dp(8));
        root.addView(note);
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
