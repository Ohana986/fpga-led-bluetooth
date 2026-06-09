package de.kai_morich.simple_bluetooth_le_terminal;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;

import java.util.ArrayDeque;

/**
 * 传感器创意独立页面（三合一）：音乐律动 / 姿态控灯 / 摇一摇。
 * 页面内用 {@link LedStripView}+{@link EffectEngine} 实时模拟 8 颗灯，
 * 传感器同时调制本地预览与真实 FPGA（发命令），两边效果一致。
 * type 通过 argument "type" 传入：0=音乐 1=姿态 2=摇一摇。
 */
public class SensorFragment extends Fragment implements ServiceConnection, SerialListener, SensorEventListener {

    public static final int TYPE_MUSIC = 0, TYPE_POSTURE = 1, TYPE_SHAKE = 2, TYPE_TOUCH = 3;

    private static final int C_MODE=0x01, C_COLOR=0x02, C_RGB=0x03, C_BRIGHT=0x04,
            C_DIR=0x06, C_MUSIC=0x09, C_SENSOR=0x0A, C_PIX=0x12;
    private static final int MODE_EXT = 19;     // FPGA: app-computed true-color pixel mode

    private int type = TYPE_MUSIC;

    private SerialService service;
    private LedStripView ledView;
    private EffectEngine engine = new EffectEngine();
    private TextView titleText, statusText, mainText, subText, hintText;
    private TextView touchSpeedLabel, touchBrightnessLabel;
    private View bar, colorView, musicOptions;
    private View touchOptions;
    private Button actionBtn;
    private SeekBar touchSpeed, touchBrightness;
    private Spinner touchColorMode, touchFadeMode, musicColorMode;

    private boolean enabled = false;
    private int shakeCount = 0;
    private static final int TOUCH_FULL_LEVEL = 255;
    private final int[] touchColors = new int[8];
    private final int[] touchLevels = new int[8];
    private final int[] touchActiveLevels = new int[8];
    private final int[] touchRelease = new int[8];
    private int touchFadeSpeed = 25;
    private int touchBrightnessPercent = 100;
    private int touchGradientMode = 0;
    private int touchFadeModeValue = 1;
    private boolean touchDirty = false;
    private final int[] musicColors = new int[8];
    private int musicGradientMode = 0;
    private int musicPhase = 0;

    // 重力流体（手机端粒子模拟）：原始重力分量 + 模拟器
    private float gravX = 0f, gravY = 0f;
    private long lastPixSend = 0;
    private final GravitySim sim = new GravitySim();

    // 动画
    private final Handler anim = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (type == TYPE_POSTURE) {
                float gnx = clampf(-gravX / 9.8f, -1f, 1f);
                float gny = clampf( gravY / 9.8f, -1f, 1f);
                if (enabled) {
                    sim.step(gnx, gny);
                    float mag = clampf((float)Math.sqrt(gnx*gnx + gny*gny), 0f, 1f);
                    int[] cols = sim.render(gnx, gny, postureBrightness(mag));
                    if (ledView != null) ledView.setColors(cols);
                    setBar(mag);
                    long now = SystemClock.uptimeMillis();
                    if (now - lastPixSend >= 33) {
                        lastPixSend = now;
                        sendPixels(cols);
                        mainText.setText(getString(R.string.label_tilt, gnx, gny));
                    }
                } else {
                    if (ledView != null) ledView.setColors(new int[8]);   // 关灯
                    setBar(0f);
                }
            } else if (type == TYPE_TOUCH) {
                boolean active = false;
                int maxLevel = 0;
                if (enabled) {
                    for (int i = 0; i < 8; i++) {
                        if (touchActiveLevels[i] > 0) {
                            touchLevels[i] = touchActiveLevels[i];
                            touchRelease[i] = 0;
                            touchColors[i] = touchColor(0, touchLevels[i]);
                        } else if (touchLevels[i] > 0) {
                            touchRelease[i] = Math.min(255, touchRelease[i] + touchFadeStep());
                            touchLevels[i] = touchFadeLevel(touchRelease[i]);
                            touchColors[i] = touchLevels[i] > 0 ? touchColor(touchRelease[i], touchLevels[i]) : 0;
                        } else {
                            touchRelease[i] = 255;
                            touchColors[i] = 0;
                        }
                        if (touchLevels[i] > 0) {
                            active = true;
                            if (touchLevels[i] > maxLevel) maxLevel = touchLevels[i];
                        }
                    }
                    if (ledView != null) ledView.setColors(touchColors);
                    setBar(maxLevel / 255f);
                    if (touchDirty || active) {
                        long now = SystemClock.uptimeMillis();
                        if (now - lastPixSend >= 33) {
                            lastPixSend = now;
                            sendPixels(touchColors);
                            mainText.setText(getString(R.string.label_touch, maxLevel));
                            touchDirty = active;
                        }
                    }
                } else {
                    if (ledView != null) ledView.setColors(new int[8]);
                    setBar(0f);
                }
            } else {
                if (type == TYPE_MUSIC) {
                    if (ledView != null) ledView.setColors(musicColors);
                } else {
                    engine.step();
                    if (ledView != null) ledView.setColors(engine.render());
                }
            }
            anim.postDelayed(this, 16);   // ~60fps 预览
        }
    };

    // 传感器
    private SensorManager sensorManager;
    private Sensor accel;
    private long lastShake = 0;

    // 音乐
    private volatile boolean musicOn = false;
    private Thread musicThread;
    private ActivityResultLauncher<String> micPermissionLauncher;

    public static SensorFragment newInstance(int type) {
        SensorFragment f = new SensorFragment();
        Bundle b = new Bundle();
        b.putInt("type", type);
        f.setArguments(b);
        return f;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) type = getArguments().getInt("type", TYPE_MUSIC);
        sensorManager = (SensorManager) requireActivity().getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        micPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> { if (granted) startMusic(); else { enabled=false; updateActionBtn(); toast(getString(R.string.mic_permission_needed)); } });
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_sensor_page, container, false);
        ledView    = v.findViewById(R.id.sensor_led);
        titleText  = v.findViewById(R.id.sensor_title);
        statusText = v.findViewById(R.id.sensor_status);
        mainText   = v.findViewById(R.id.sensor_main);
        subText    = v.findViewById(R.id.sensor_sub);
        hintText   = v.findViewById(R.id.sensor_hint);
        bar        = v.findViewById(R.id.sensor_bar);
        colorView  = v.findViewById(R.id.sensor_color);
        musicOptions = v.findViewById(R.id.music_options);
        musicColorMode = v.findViewById(R.id.music_color_mode);
        touchOptions = v.findViewById(R.id.touch_options);
        touchSpeedLabel = v.findViewById(R.id.touch_speed_label);
        touchBrightnessLabel = v.findViewById(R.id.touch_brightness_label);
        touchBrightness = v.findViewById(R.id.touch_brightness);
        touchSpeed = v.findViewById(R.id.touch_speed);
        touchColorMode = v.findViewById(R.id.touch_color_mode);
        touchFadeMode = v.findViewById(R.id.touch_fade_mode);
        actionBtn  = v.findViewById(R.id.sensor_action);
        bar.setPivotX(0f);
        setBar(0f);

        // 按类型初始化引擎与文案
        switch (type) {
            case TYPE_MUSIC:
                titleText.setText(R.string.music_page);
                hintText.setText(R.string.music_hint);
                if (musicOptions != null) musicOptions.setVisibility(View.VISIBLE);
                setupMusicOptions();
                renderMusicColors(0);
                if (ledView != null) ledView.setColors(musicColors);
                mainText.setText(getString(R.string.label_level, 0));
                break;
            case TYPE_POSTURE:
                titleText.setText(R.string.posture_page);
                hintText.setText(R.string.posture_hint);
                mainText.setText(getString(R.string.label_tilt, 0f, 0f));
                break;
            case TYPE_SHAKE:
                titleText.setText(R.string.shake_page);
                hintText.setText(R.string.shake_hint);
                engine.mode = 1; engine.setCustom(Color.RED);
                colorView.setVisibility(View.VISIBLE);
                colorView.setBackgroundColor(Color.RED);
                mainText.setText(getString(R.string.label_shakes, 0));
                break;
            case TYPE_TOUCH:
                titleText.setText(R.string.touch_page);
                hintText.setText(R.string.touch_hint);
                mainText.setText(getString(R.string.label_touch, 0));
                if (touchOptions != null) touchOptions.setVisibility(View.VISIBLE);
                setupTouchOptions();
                ledView.setOnTouchListener((view, event) -> handleTouchEvent(event));
                break;
        }
        subText.setText(R.string.sensor_idle);

        actionBtn.setOnClickListener(x -> toggleEnabled());
        updateActionBtn();
        updateStatus(false);
        return v;
    }

    private void toggleEnabled() {
        enabled = !enabled;
        if (enabled) {
            applyInitialMode();
            if (type == TYPE_MUSIC) requestMic();
            else if (type != TYPE_TOUCH && accel != null) sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
            if (type == TYPE_POSTURE) startPostureStream();
            if (type == TYPE_TOUCH) startTouchStream();
            subText.setText(R.string.sensor_running);
        } else {
            stopMusic();
            if (accel != null) sensorManager.unregisterListener(this);
            engine.musicLevel = 0;
            if (type == TYPE_MUSIC) sendPixels(null);
            if (type == TYPE_POSTURE) stopPostureStream();
            if (type == TYPE_TOUCH) stopTouchStream();
            subText.setText(R.string.sensor_idle);
        }
        updateActionBtn();
    }

    private void updateActionBtn() {
        if (actionBtn != null) actionBtn.setText(enabled ? R.string.disable : R.string.enable);
    }

    // ---------------- 传感器 ----------------
    @Override
    public void onSensorChanged(SensorEvent event) {
        float ax = event.values[0], ay = event.values[1], az = event.values[2];
        long now = SystemClock.uptimeMillis();
        if (type == TYPE_POSTURE) {
            gravX = ax; gravY = ay;   // 记录重力分量，流体在 tick 里模拟
        } else if (type == TYPE_SHAKE) {
            double mag = Math.sqrt(ax*ax + ay*ay + az*az);
            if (mag > 22.0 && now - lastShake > 600) {
                lastShake = now;
                int c = Color.rgb((int)(Math.random()*256),(int)(Math.random()*256),(int)(Math.random()*256));
                engine.setCustom(c);
                sendFrame(C_RGB, Color.red(c), Color.green(c), Color.blue(c));
                shakeCount++;
                mainText.setText(getString(R.string.label_shakes, shakeCount));
                if (colorView != null) colorView.setBackgroundColor(c);
                setBar(1f);
                bar.postDelayed(() -> setBar(0f), 200);
            }
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    /** Send 8 final RGB pixels to FPGA: AA 12 R0 G0 B0 ... R7 G7 B7 55. */
    private synchronized void sendPixels(int[] colors) {
        if (service == null || !service.isConnected()) return;
        byte[] f = new byte[27];
        f[0] = (byte)0xAA; f[1] = (byte)C_PIX;
        for (int i = 0; i < 8; i++) {
            int color = (colors != null && i < colors.length) ? colors[i] : 0;
            f[2 + i*3] = (byte)Color.red(color);
            f[3 + i*3] = (byte)Color.green(color);
            f[4 + i*3] = (byte)Color.blue(color);
        }
        f[26] = (byte)0x55;
        try { service.write(f); } catch (Exception ignored) {}
    }

    private void startPostureStream() {
        gravX = 0f;
        gravY = 0f;
        lastPixSend = 0;
        sim.reset();
        int[] cols = sim.render(0f, 0f, postureBrightness(0f));
        if (ledView != null) ledView.setColors(cols);
        sendPixels(cols);
    }

    private int postureBrightness(float mag) {
        float k = clampf(mag, 0f, 1f);
        k = k * k * (3f - 2f * k);
        return 4 + Math.round(k * 251f);
    }

    private void stopPostureStream() {
        lastPixSend = 0;
        if (ledView != null) ledView.setColors(new int[8]);
        setBar(0f);
        sendPixels(null);
    }

    private void startTouchStream() {
        clearTouchState();
        lastPixSend = 0;
        if (ledView != null) ledView.setColors(touchColors);
        sendPixels(touchColors);
        mainText.setText(getString(R.string.label_touch, 0));
    }

    private void stopTouchStream() {
        clearTouchState();
        lastPixSend = 0;
        if (ledView != null) ledView.setColors(touchColors);
        setBar(0f);
        sendPixels(null);
        mainText.setText(getString(R.string.label_touch, 0));
    }

    private void clearTouchState() {
        for (int i = 0; i < 8; i++) {
            touchLevels[i] = 0;
            touchActiveLevels[i] = 0;
            touchRelease[i] = 255;
            touchColors[i] = 0;
        }
        touchDirty = true;
    }

    private boolean handleTouchEvent(MotionEvent event) {
        if (type != TYPE_TOUCH || ledView == null) return false;
        if (!enabled) return false;
        if (ledView.getParent() != null) {
            ledView.getParent().requestDisallowInterceptTouchEvent(
                    event.getActionMasked() != MotionEvent.ACTION_UP &&
                            event.getActionMasked() != MotionEvent.ACTION_CANCEL);
        }
        for (int i = 0; i < 8; i++) touchActiveLevels[i] = 0;

        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            int skipPointer = action == MotionEvent.ACTION_POINTER_UP ? event.getActionIndex() : -1;
            for (int p = 0; p < event.getPointerCount(); p++) {
                if (p == skipPointer) continue;
                int idx = ledView.hitTestLed(event.getX(p), event.getY(p));
                if (idx < 0 || idx >= 8) continue;
                touchActiveLevels[idx] = TOUCH_FULL_LEVEL;
            }
        }

        int maxLevel = 0;
        for (int i = 0; i < 8; i++) {
            if (touchActiveLevels[i] > 0) {
                touchLevels[i] = touchActiveLevels[i];
                touchRelease[i] = 0;
            }
            touchColors[i] = touchLevels[i] > 0 ? touchColor(touchRelease[i], touchLevels[i]) : 0;
            if (touchLevels[i] > maxLevel) maxLevel = touchLevels[i];
        }
        touchDirty = true;
        if (ledView != null) ledView.setColors(touchColors);
        setBar(maxLevel / 255f);
        mainText.setText(getString(R.string.label_touch, maxLevel));
        long now = SystemClock.uptimeMillis();
        if (now - lastPixSend >= 16) {
            lastPixSend = now;
            sendPixels(touchColors);
        }
        return true;
    }

    private void setupTouchOptions() {
        if (touchBrightness != null) {
            touchBrightnessPercent = touchBrightness.getProgress();
            updateTouchBrightnessLabel();
            touchBrightness.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    touchBrightnessPercent = progress;
                    updateTouchBrightnessLabel();
                    refreshTouchColors();
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) { refreshTouchColors(); }
            });
        }
        if (touchSpeed != null) {
            touchFadeSpeed = touchSpeed.getProgress();
            updateTouchSpeedLabel();
            touchSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    touchFadeSpeed = progress;
                    updateTouchSpeedLabel();
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
        }
        if (touchColorMode != null) {
            touchColorMode.setSelection(touchGradientMode);
            touchColorMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    touchGradientMode = position;
                    refreshTouchColors();
                }
                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
        }
        if (touchFadeMode != null) {
            touchFadeMode.setSelection(touchFadeModeValue);
            touchFadeMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    touchFadeModeValue = position;
                    refreshTouchColors();
                }
                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
        }
    }

    private void updateTouchSpeedLabel() {
        if (touchSpeedLabel != null) touchSpeedLabel.setText(getString(R.string.touch_fade_speed, touchFadeSpeed));
    }

    private void updateTouchBrightnessLabel() {
        if (touchBrightnessLabel != null) touchBrightnessLabel.setText(getString(R.string.touch_relative_brightness, touchBrightnessPercent));
    }

    private void refreshTouchColors() {
        int maxLevel = 0;
        for (int i = 0; i < 8; i++) {
            touchColors[i] = touchLevels[i] > 0 ? touchColor(touchRelease[i], touchLevels[i]) : 0;
            if (touchLevels[i] > maxLevel) maxLevel = touchLevels[i];
        }
        if (ledView != null) ledView.setColors(touchColors);
        setBar(maxLevel / 255f);
        if (enabled && maxLevel > 0) {
            sendPixels(touchColors);
            touchDirty = true;
        }
    }

    private int touchFadeStep() {
        return 1 + (touchFadeSpeed * 10) / 100;
    }

    private int touchFadeLevel(int release) {
        release = Math.max(0, Math.min(255, release));
        int inv = 255 - release;
        switch (touchFadeModeValue) {
            case 0: return inv;
            case 2: return (inv * inv) / 255;
            default: return (int)(255f * (float)Math.pow(inv / 255f, 1.6f));
        }
    }

    private int touchColor(int release, int level) {
        level = Math.max(0, Math.min(255, level));
        level = Math.max(0, Math.min(255, level * touchBrightnessPercent / 100));
        int base = touchGradientColor(release);
        int r = Color.red(base) * level / 255;
        int g = Color.green(base) * level / 255;
        int b = Color.blue(base) * level / 255;
        return Color.rgb(r, g, b);
    }

    private int touchGradientColor(int release) {
        release = Math.max(0, Math.min(255, release));
        switch (touchGradientMode) {
            case 1:
                return blend3(0xFFFFFFFF, 0xFFFF9A20, 0xFFFF2040, release);
            case 2:
                return Color.HSVToColor(new float[]{(release * 240f / 255f + 185f) % 360f, 1f, 1f});
            case 3:
                return blend3(0xFFFFFFFF, 0xFFB8F7FF, 0xFF35D5FF, release);
            default:
                return blend3(0xFF35D5FF, 0xFF735BFF, 0xFFFF4FD8, release);
        }
    }

    private int blend3(int c0, int c1, int c2, int t) {
        if (t < 128) return blend(c0, c1, t * 2);
        return blend(c1, c2, (t - 128) * 2);
    }

    private int blend(int a, int b, int t) {
        t = Math.max(0, Math.min(255, t));
        int r = Color.red(a) + (Color.red(b) - Color.red(a)) * t / 255;
        int g = Color.green(a) + (Color.green(b) - Color.green(a)) * t / 255;
        int bl = Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t / 255;
        return Color.rgb(r, g, bl);
    }

    private static float clampf(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }

    // ---------------- 音乐 ----------------
    private void setupMusicOptions() {
        if (musicColorMode == null) return;
        musicColorMode.setSelection(musicGradientMode);
        musicColorMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                musicGradientMode = position;
                renderMusicColors(engine.musicLevel);
                if (ledView != null) ledView.setColors(musicColors);
                if (enabled) sendPixels(musicColors);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void requestMic() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            startMusic();
        else
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
    }

    private void startMusic() {
        if (musicOn) return;
        renderMusicColors(0);
        sendPixels(musicColors);
        musicOn = true;
        musicThread = new Thread(this::musicLoop, "music-react");
        musicThread.start();
    }

    private void stopMusic() {
        musicOn = false;
        if (musicThread != null) { musicThread.interrupt(); musicThread = null; }
    }

    @SuppressWarnings("MissingPermission")
    private void musicLoop() {
        int sampleRate = 8000;
        int minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) minBuf = 1024;
        AudioRecord recorder = null;
        try {
            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2);
            short[] buf = new short[minBuf];
            recorder.startRecording();
            while (musicOn && !Thread.currentThread().isInterrupted()) {
                int n = recorder.read(buf, 0, buf.length);
                if (n > 0) {
                    long sum = 0;
                    for (int i = 0; i < n; i++) sum += (long)buf[i]*buf[i];
                    double rms = Math.sqrt((double)sum / n);
                    final int level = (int)Math.min(255, rms / 32767.0 * 255 * 6);
                    engine.musicLevel = level;
                    renderMusicColors(level);
                    sendPixels(musicColors);
                    runOnUi(() -> {
                        mainText.setText(getString(R.string.label_level, level));
                        setBar(level / 255f);
                        if (ledView != null) ledView.setColors(musicColors);
                    });
                }
                try { Thread.sleep(50); } catch (InterruptedException ie) { break; }
            }
        } catch (Exception ignored) {
        } finally {
            if (recorder != null) { try { recorder.stop(); } catch (Exception ignored) {} recorder.release(); }
            engine.musicLevel = 0;
            renderMusicColors(0);
            sendPixels(null);
        }
    }

    private void renderMusicColors(int level) {
        level = Math.max(0, Math.min(255, level));
        musicPhase = (musicPhase + 11 + level / 18) & 0xFF;
        for (int i = 0; i < 8; i++) {
            int wave = Math.max(0, level - Math.abs(i - 3) * 18);
            int t = Math.max(0, Math.min(255, wave + musicPhase / 5));
            int base = musicGradientColor(t);
            int sparkle = level > 170 && ((musicPhase / 16 + i) & 3) == 0 ? 32 : 0;
            int r = Math.min(255, Color.red(base) * wave / 255 + sparkle);
            int g = Math.min(255, Color.green(base) * wave / 255 + sparkle);
            int b = Math.min(255, Color.blue(base) * wave / 255 + sparkle);
            musicColors[i] = Color.rgb(r, g, b);
        }
    }

    private int musicGradientColor(int t) {
        t = Math.max(0, Math.min(255, t));
        switch (musicGradientMode) {
            case 1:
                return blend3(0xFF002040, 0xFF00C8FF, 0xFFFFFFFF, t);
            case 2:
                return blend3(0xFF240000, 0xFFFF5A00, 0xFFFFFFFF, t);
            case 3:
                return Color.HSVToColor(new float[]{(260f - t * 260f / 255f + musicPhase) % 360f, 1f, 1f});
            default:
                return GravitySim.palette(t);
        }
    }

    // ---------------- 发送 ----------------
    private synchronized void sendFrame(int cmd, int d1, int d2, int d3) {
        if (service == null || !service.isConnected()) return;   // 未连接时仅本地预览
        byte[] frame = { (byte)0xAA, (byte)cmd, (byte)d1, (byte)d2, (byte)d3, (byte)0x55 };
        try { service.write(frame); } catch (Exception ignored) {}
    }

    private void applyInitialMode() {
        // 进入页面时把预览所用的模式同步给 FPGA，保证两边一致
        switch (type) {
            case TYPE_MUSIC:
                if (enabled) {
                    sendFrame(C_MODE, MODE_EXT, 0, 0);
                    sendPixels(musicColors);
                }
                break;
            case TYPE_POSTURE:
                if (enabled) {
                    sendFrame(C_MODE, MODE_EXT, 0, 0);   // FPGA external true-color pixel mode
                }
                break;
            case TYPE_TOUCH:
                if (enabled) {
                    sendFrame(C_MODE, MODE_EXT, 0, 0);   // FPGA external true-color pixel mode
                }
                break;
            case TYPE_SHAKE:   sendFrame(C_MODE, 1, 0, 0);
                sendFrame(C_RGB, engine.customR, engine.customG, engine.customB); break;
        }
    }

    // ---------------- 生命周期 / 服务 ----------------
    @Override public void onStart() {
        super.onStart();
        requireActivity().bindService(new Intent(requireActivity(), SerialService.class), this, Context.BIND_AUTO_CREATE);
    }

    @Override public void onStop() {
        // 不 detach/unbind，保持 BLE 连接跨页面存活
        anim.removeCallbacks(tick);
        if (accel != null) sensorManager.unregisterListener(this);
        stopMusic();
        if (type == TYPE_POSTURE) stopPostureStream();
        if (type == TYPE_TOUCH) stopTouchStream();
        super.onStop();
    }

    @Override public void onDestroyView() {
        try { requireActivity().unbindService(this); } catch (Exception ignored) {}
        super.onDestroyView();
    }

    @Override public void onResume() {
        super.onResume();
        AppCompatActivity act = (AppCompatActivity) getActivity();
        if (act != null && act.getSupportActionBar() != null) {
            act.getSupportActionBar().show();
            act.getSupportActionBar().setTitle(titleTextString());
        }
        // 从后台返回时恢复传感器监听（修复 onStop 反注册后失效）
        if (enabled && type != TYPE_MUSIC && type != TYPE_TOUCH && accel != null)
            sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
        if (service != null) service.attach(this);  // 重新接管 BLE listener
        if (enabled && service != null && service.isConnected()) {
            applyInitialMode();
            if (type == TYPE_POSTURE) startPostureStream();
            if (type == TYPE_TOUCH) startTouchStream();
        }
        anim.removeCallbacks(tick);
        anim.post(tick);
    }

    private String titleTextString() {
        switch (type) {
            case TYPE_POSTURE: return getString(R.string.posture_page);
            case TYPE_SHAKE:   return getString(R.string.shake_page);
            case TYPE_TOUCH:   return getString(R.string.touch_page);
            default:           return getString(R.string.music_page);
        }
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((SerialService.SerialBinder) binder).getService();
        service.attach(this);
        boolean c = service.isConnected();
        updateStatus(c);
        if (c) applyInitialMode();
    }

    @Override public void onServiceDisconnected(ComponentName name) { service = null; updateStatus(false); }

    // ---------------- UI ----------------
    private void setBar(float frac) {
        if (bar == null) return;
        frac = Math.max(0f, Math.min(1f, frac));
        bar.setScaleX(frac);
    }

    private void updateStatus(boolean conn) {
        if (statusText != null) {
            statusText.setText(conn ? R.string.connected : R.string.disconnected);
            statusText.setBackgroundResource(conn ? R.drawable.tech_chip_ready : R.drawable.tech_chip_offline);
        }
    }

    private void runOnUi(Runnable r) { if (getActivity()!=null) getActivity().runOnUiThread(r); }
    private void toast(String s) { runOnUi(() -> { if (getActivity()!=null) Toast.makeText(getActivity(), s, Toast.LENGTH_SHORT).show(); }); }

    // ---------------- SerialListener ----------------
    @Override public void onSerialConnect() { updateStatus(true); applyInitialMode(); }
    @Override public void onSerialConnectError(Exception e) { updateStatus(false); }
    @Override public void onSerialRead(byte[] data) {}
    @Override public void onSerialRead(ArrayDeque<byte[]> datas) {}
    @Override public void onSerialIoError(Exception e) { updateStatus(false); }
}
