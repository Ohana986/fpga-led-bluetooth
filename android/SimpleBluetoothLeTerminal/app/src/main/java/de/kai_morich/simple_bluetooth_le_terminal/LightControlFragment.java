package de.kai_morich.simple_bluetooth_le_terminal;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;

import java.util.ArrayDeque;

/**
 * RGB 灯控主面板（App 主界面）。自带 BLE 连接，圆盘取色拖动即时发送。
 * 传感器创意拆分到独立的 {@link SensorFragment}，本页只提供入口按钮。
 * 协议见 项目总体设计.md §4。
 */
public class LightControlFragment extends Fragment implements ServiceConnection, SerialListener {

    private static final int C_MODE=0x01, C_RGB=0x03, C_BRIGHT=0x04,
            C_SPEED=0x05, C_DIR=0x06, C_PLAY=0x07, C_CLEAR=0x08, C_SCENE=0x0B, C_AUTO=0x0C;

    private static final int MODE_COUNT = 18;

    private enum Conn { False, Pending, True }
    private Conn connected = Conn.False;
    private boolean initialStart = true;
    private String deviceAddress;

    private SerialService service;
    private TextView statusText, lastSentText;
    private Button connectBtn;
    private View colorPreview;
    private ColorWheelView wheel;
    private SeekBar seekBright, seekSpeed;
    private Switch autoSwitch;

    private int currentMode = 1;
    private boolean playing = true;
    private boolean updatingAutoSwitch = false;

    private long lastSliderSend = 0, lastWheelSend = 0;
    private static final long SLIDER_INTERVAL_MS = 60;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) deviceAddress = getArguments().getString("device");
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_light_control, container, false);
        statusText   = v.findViewById(R.id.lc_status);
        lastSentText = v.findViewById(R.id.lc_last_sent);
        connectBtn   = v.findViewById(R.id.lc_connect);
        colorPreview = v.findViewById(R.id.lc_color_preview);
        wheel        = v.findViewById(R.id.lc_color_wheel);
        seekBright   = v.findViewById(R.id.lc_seek_brightness);
        seekSpeed    = v.findViewById(R.id.lc_seek_speed);
        autoSwitch   = v.findViewById(R.id.lc_switch_auto);

        buildModeGrid(v);
        buildSceneGrid(v);

        connectBtn.setOnClickListener(x -> {
            if (service != null && service.isConnected()) disconnect();
            else openDevicePicker();
        });
        v.findViewById(R.id.lc_language).setOnClickListener(x -> LanguageUtil.showLanguageDialog(this));

        v.findViewById(R.id.lc_prev).setOnClickListener(x -> sendMode((currentMode + MODE_COUNT - 1) % MODE_COUNT));
        v.findViewById(R.id.lc_next).setOnClickListener(x -> sendMode((currentMode + 1) % MODE_COUNT));
        v.findViewById(R.id.lc_play).setOnClickListener(x -> { playing = !playing; sendFrame(C_PLAY, playing?1:0,0,0); });
        v.findViewById(R.id.lc_clear).setOnClickListener(x -> { setAutoSwitchChecked(false); sendFrame(C_CLEAR,0,0,0); });

        // 颜色圆盘：拖动即时发送
        wheel.setColor(Color.RED);
        updatePreview(Color.RED);
        wheel.setOnColorChangeListener((color, fromUser, finished) -> {
            updatePreview(color);
            long now = SystemClock.uptimeMillis();
            if (finished || now - lastWheelSend >= SLIDER_INTERVAL_MS) {
                lastWheelSend = now;
                sendFrame(C_RGB, Color.red(color), Color.green(color), Color.blue(color));
            }
        });
        v.findViewById(R.id.lc_random).setOnClickListener(x -> {
            int c = Color.rgb((int)(Math.random()*256),(int)(Math.random()*256),(int)(Math.random()*256));
            wheel.setColor(c); updatePreview(c);
            sendFrame(C_RGB, Color.red(c), Color.green(c), Color.blue(c));
        });

        seekBright.setOnSeekBarChangeListener(throttled(C_BRIGHT));
        seekSpeed.setOnSeekBarChangeListener(throttled(C_SPEED));
        ((Switch)v.findViewById(R.id.lc_switch_direction)).setOnCheckedChangeListener((b,c)-> sendFrame(C_DIR, c?1:0,0,0));
        autoSwitch.setOnCheckedChangeListener((b,c)-> { if (!updatingAutoSwitch) sendFrame(C_AUTO, c?1:0,0,0); });

        // 传感器创意 → 独立页面
        v.findViewById(R.id.lc_btn_music).setOnClickListener(x -> openSensor(SensorFragment.TYPE_MUSIC));
        v.findViewById(R.id.lc_btn_posture).setOnClickListener(x -> openSensor(SensorFragment.TYPE_POSTURE));
        v.findViewById(R.id.lc_btn_shake).setOnClickListener(x -> openSensor(SensorFragment.TYPE_SHAKE));
        v.findViewById(R.id.lc_btn_touch).setOnClickListener(x -> openSensor(SensorFragment.TYPE_TOUCH));

        updateStatus(false);
        return v;
    }

    // ---------------- 宫格 ----------------
    private GridLayout.LayoutParams cell() {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = dp(46);
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1, 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        return lp;
    }

    private void buildModeGrid(View v) {
        GridLayout g = v.findViewById(R.id.lc_mode_grid);
        String[] names = getResources().getStringArray(R.array.light_modes);
        for (int i = 0; i < names.length; i++) {
            final int mode = i;
            Button b = new Button(getContext());
            b.setText(i + " " + names[i]);
            b.setAllCaps(false);
            b.setTextColor(Color.WHITE);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            b.setBackgroundResource(R.drawable.tech_button_neutral);
            b.setPadding(2,2,2,2);
            b.setLayoutParams(cell());
            b.setOnClickListener(x -> sendMode(mode));
            g.addView(b);
        }
    }

    private void buildSceneGrid(View v) {
        GridLayout g = v.findViewById(R.id.lc_scene_grid);
        String[] names = getResources().getStringArray(R.array.light_scenes);
        for (int i = 0; i < names.length; i++) {
            final int scene = i;
            Button b = new Button(getContext());
            b.setText(names[i]);
            b.setAllCaps(false);
            b.setTextColor(Color.WHITE);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            b.setBackgroundResource(R.drawable.tech_button_primary);
            b.setLayoutParams(cell());
            b.setOnClickListener(x -> sendScene(scene));
            g.addView(b);
        }
    }

    private void updatePreview(int color) { if (colorPreview != null) colorPreview.setBackgroundColor(color); }

    private void sendMode(int mode) {
        currentMode = mode;
        setAutoSwitchChecked(mode == 17);
        sendFrame(C_MODE, mode, 0, 0);
    }

    private void sendScene(int scene) {
        setAutoSwitchChecked(scene == 5);
        sendFrame(C_SCENE, scene, 0, 0);
    }

    private void setAutoSwitchChecked(boolean checked) {
        if (autoSwitch == null || autoSwitch.isChecked() == checked) return;
        updatingAutoSwitch = true;
        autoSwitch.setChecked(checked);
        updatingAutoSwitch = false;
    }

    private SeekBar.OnSeekBarChangeListener throttled(final int cmd) {
        return new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                long now = SystemClock.uptimeMillis();
                if (now - lastSliderSend >= SLIDER_INTERVAL_MS) { lastSliderSend = now; sendFrame(cmd, p, 0, 0); }
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) { sendFrame(cmd, s.getProgress(), 0, 0); }
        };
    }

    // ---------------- 发送 ----------------
    private synchronized void sendFrame(int cmd, int d1, int d2, int d3) {
        if (service == null || !service.isConnected()) {
            updateStatus(false);
            toast(getString(R.string.not_connected));
            return;
        }
        byte[] frame = { (byte)0xAA, (byte)cmd, (byte)d1, (byte)d2, (byte)d3, (byte)0x55 };
        try {
            service.write(frame);
            final String hex = TextUtil.toHexString(frame);
            if (lastSentText != null) lastSentText.post(() -> lastSentText.setText("TX  " + hex));
        } catch (Exception e) {
            toast(getString(R.string.send_failed, e.getMessage()));
        }
    }

    // ---------------- 导航 ----------------
    private void openDevicePicker() {
        getParentFragmentManager().beginTransaction()
                .replace(R.id.fragment, new DevicesFragment(), "devices").addToBackStack(null).commit();
    }

    private void openSensor(int type) {
        getParentFragmentManager().beginTransaction()
                .replace(R.id.fragment, SensorFragment.newInstance(type), "sensor").addToBackStack(null).commit();
    }

    // ---------------- 连接 ----------------
    private void connect() {
        try {
            BluetoothDevice device = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(deviceAddress);
            connected = Conn.Pending;
            if (statusText != null) { statusText.setText(R.string.connecting); statusText.setBackgroundResource(R.drawable.tech_chip_ready); }
            SerialSocket socket = new SerialSocket(requireActivity().getApplicationContext(), device);
            service.connect(socket);
        } catch (Exception e) {
            onSerialConnectError(e);
        }
    }

    private void disconnect() {
        connected = Conn.False;
        if (service != null) service.disconnect();
        updateStatus(false);
    }

    // ---------------- 生命周期 / 服务 ----------------
    @Override public void onStart() {
        super.onStart();
        requireActivity().startService(new Intent(requireActivity(), SerialService.class));
        requireActivity().bindService(new Intent(requireActivity(), SerialService.class), this, Context.BIND_AUTO_CREATE);
    }

    @Override public void onStop() {
        // 不 detach/unbind，保持 BLE 连接跨页面存活
        AppCompatActivity act = (AppCompatActivity) getActivity();
        if (act != null && act.getSupportActionBar() != null) act.getSupportActionBar().show();
        super.onStop();
    }

    @Override public void onDestroyView() {
        if (service != null) { service.detach(); }
        try { requireActivity().unbindService(this); } catch (Exception ignored) {}
        service = null;
        super.onDestroyView();
    }

    @Override public void onResume() {
        super.onResume();
        AppCompatActivity act = (AppCompatActivity) getActivity();
        if (act != null && act.getSupportActionBar() != null) act.getSupportActionBar().hide();
        if (service != null) service.attach(this);  // 从传感器页返回时重新接管
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((SerialService.SerialBinder) binder).getService();
        service.attach(this);
        if (initialStart && deviceAddress != null && !service.isConnected()) {
            initialStart = false;
            requireActivity().runOnUiThread(this::connect);
        } else {
            updateStatus(service.isConnected());
        }
    }

    @Override public void onServiceDisconnected(ComponentName name) { service = null; updateStatus(false); }

    // ---------------- UI ----------------
    private void updateStatus(boolean conn) {
        connected = conn ? Conn.True : (connected==Conn.Pending?Conn.Pending:Conn.False);
        if (statusText != null) {
            statusText.setText(conn ? R.string.connected : R.string.disconnected);
            statusText.setBackgroundResource(conn ? R.drawable.tech_chip_ready : R.drawable.tech_chip_offline);
        }
        if (connectBtn != null) connectBtn.setText(conn ? R.string.disconnect : R.string.connect);
    }

    private void toast(String s) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> { if (getActivity()!=null) Toast.makeText(getActivity(), s, Toast.LENGTH_SHORT).show(); });
    }

    private int dp(int d) { return Math.round(getResources().getDisplayMetrics().density * d); }

    // ---------------- SerialListener ----------------
    @Override public void onSerialConnect() { updateStatus(true); }
    @Override public void onSerialConnectError(Exception e) { updateStatus(false); toast(getString(R.string.connection_failed, e.getMessage())); }
    @Override public void onSerialRead(byte[] data) {}
    @Override public void onSerialRead(ArrayDeque<byte[]> datas) {}
    @Override public void onSerialIoError(Exception e) { updateStatus(false); }
}
