package de.kai_morich.simple_bluetooth_le_terminal;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

public class QuickSendFragment extends Fragment implements ServiceConnection, SerialListener {

    private SerialService service;
    private TextView statusText;
    private TextView lastSentText;
    private TextView logText;
    private EditText customText;
    private CheckBox customHex;
    private final StringBuilder logBuffer = new StringBuilder();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss", Locale.US);

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_quick_send, container, false);
        statusText = view.findViewById(R.id.quick_status);
        lastSentText = view.findViewById(R.id.quick_last_sent);
        logText = view.findViewById(R.id.quick_log);
        customText = view.findViewById(R.id.quick_custom_text);
        customHex = view.findViewById(R.id.quick_custom_hex);

        bindPreset(view, R.id.quick_start, "START", "START", false);
        bindPreset(view, R.id.quick_stop, "STOP", "STOP", false);
        bindPreset(view, R.id.quick_ping, "PING", "PING", false);
        bindPreset(view, R.id.quick_reset, "RESET", "RESET", false);
        bindPreset(view, R.id.quick_led_on, "LED ON", "LED ON", false);
        bindPreset(view, R.id.quick_led_off, "LED OFF", "LED OFF", false);
        bindPreset(view, R.id.quick_status_query, "STATUS", "STATUS?", false);
        bindPreset(view, R.id.quick_save, "SAVE", "SAVE", false);
        bindPreset(view, R.id.quick_frame_heartbeat, "Heartbeat", "A5 5A 01 00", true);
        bindPreset(view, R.id.quick_frame_mode_a, "Mode A", "A5 5A 10 01", true);
        bindPreset(view, R.id.quick_frame_mode_b, "Mode B", "A5 5A 10 02", true);
        bindPreset(view, R.id.quick_frame_calibrate, "Calibrate", "A5 5A 20 01", true);

        view.findViewById(R.id.quick_custom_send).setOnClickListener(v -> sendCustom());
        updateStatus(false);
        return view;
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, MenuInflater inflater) {
        inflater.inflate(R.menu.menu_tools, menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if(item.getItemId() == R.id.language) {
            LanguageUtil.showLanguageDialog(this);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onStart() {
        super.onStart();
        requireActivity().bindService(new Intent(requireActivity(), SerialService.class), this, Context.BIND_AUTO_CREATE);
    }

    @Override
    public void onStop() {
        if (service != null)
            service.detach();
        try {
            requireActivity().unbindService(this);
        } catch (Exception ignored) {
        }
        service = null;
        super.onStop();
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((SerialService.SerialBinder) binder).getService();
        service.attach(this);
        updateStatus(service.isConnected());
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        service = null;
        updateStatus(false);
    }

    private void bindPreset(View view, int id, String label, String payload, boolean hex) {
        view.findViewById(id).setOnClickListener(v -> send(label, payload, hex));
    }

    private void sendCustom() {
        String payload = customText.getText().toString();
        if(payload.trim().isEmpty()) {
            Toast.makeText(getActivity(), R.string.empty_command, Toast.LENGTH_SHORT).show();
            return;
        }
        send(customHex.isChecked() ? getString(R.string.custom_hex) : getString(R.string.custom), payload, customHex.isChecked());
    }

    private void send(String label, String payload, boolean hex) {
        if(service == null || !service.isConnected()) {
            updateStatus(false);
            Toast.makeText(getActivity(), R.string.not_connected, Toast.LENGTH_SHORT).show();
            appendLog(getString(R.string.tx_blocked));
            return;
        }
        try {
            byte[] data;
            String display;
            if(hex) {
                data = TextUtil.fromHexString(payload);
                if(data.length == 0)
                    throw new IllegalArgumentException("no HEX bytes");
                display = TextUtil.toHexString(data);
            } else {
                data = payload.getBytes();
                display = payload;
            }
            service.write(data);
            lastSentText.setText(label + " -> " + display);
            appendLog("TX " + label + ": " + display);
        } catch (Exception e) {
            appendLog(getString(R.string.send_failed, e.getMessage()));
            Toast.makeText(getActivity(), getString(R.string.send_failed, e.getMessage()), Toast.LENGTH_SHORT).show();
        }
    }

    private void updateStatus(boolean connected) {
        if(statusText == null)
            return;
        if(connected) {
            statusText.setText(R.string.connected);
            statusText.setBackgroundResource(R.drawable.tech_chip_ready);
        } else {
            statusText.setText(R.string.disconnected);
            statusText.setBackgroundResource(R.drawable.tech_chip_offline);
        }
    }

    private void appendLog(String line) {
        if(logText == null)
            return;
        if(logBuffer.length() > 0)
            logBuffer.append('\n');
        logBuffer.append(timeFormat.format(new Date())).append("  ").append(line);
        if(logBuffer.length() > 2600)
            logBuffer.delete(0, logBuffer.length() - 2600);
        logText.setText(logBuffer);
        logText.post(() -> {
            Layout layout = logText.getLayout();
            if(layout == null)
                return;
            int scroll = layout.getLineTop(logText.getLineCount()) - logText.getHeight();
            logText.scrollTo(0, Math.max(scroll, 0));
        });
    }

    @Override
    public void onSerialConnect() {
        updateStatus(true);
        appendLog(getString(R.string.connected));
    }

    @Override
    public void onSerialConnectError(Exception e) {
        updateStatus(false);
        appendLog(getString(R.string.connection_failed, e.getMessage()));
    }

    @Override
    public void onSerialRead(byte[] data) {
        ArrayDeque<byte[]> datas = new ArrayDeque<>();
        datas.add(data);
        onSerialRead(datas);
    }

    @Override
    public void onSerialRead(ArrayDeque<byte[]> datas) {
        for(byte[] data : datas) {
            String hex = TextUtil.toHexString(data);
            String text = TextUtil.toCaretString(new String(data), true).toString();
            appendLog("RX HEX " + hex + " | " + text);
        }
    }

    @Override
    public void onSerialIoError(Exception e) {
        updateStatus(false);
        appendLog(getString(R.string.connection_lost, e.getMessage()));
    }
}
