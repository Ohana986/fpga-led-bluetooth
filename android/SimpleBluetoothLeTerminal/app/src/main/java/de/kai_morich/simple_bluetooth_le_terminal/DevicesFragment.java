package de.kai_morich.simple_bluetooth_le_terminal;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.ListFragment;

import java.util.ArrayList;
import java.util.Collections;

/**
 * show list of BLE devices
 */
public class DevicesFragment extends ListFragment {

    private enum ScanState { NONE, LE_SCAN, DISCOVERY, DISCOVERY_FINISHED }
    private ScanState scanState = ScanState.NONE;
    private static final long LE_SCAN_PERIOD = 10000; // similar to bluetoothAdapter.startDiscovery
    private final Handler leScanStopHandler = new Handler();
    private final ScanCallback leScanCallback;
    private final Runnable leScanStopCallback;
    private final BroadcastReceiver discoveryBroadcastReceiver;
    private final IntentFilter discoveryIntentFilter;

    private Menu menu;
    private BluetoothAdapter bluetoothAdapter;
    private TextView dashboardStatus;
    private TextView dashboardDeviceName;
    private TextView dashboardDeviceAddress;
    private TextView dashboardRssi;
    private TextView dashboardMtu;
    private TextView dashboardScanState;
    private final ArrayList<BluetoothUtil.Device> listItems = new ArrayList<>();
    private ArrayAdapter<BluetoothUtil.Device> listAdapter;
    ActivityResultLauncher<String[]> requestBluetoothPermissionLauncherForStartScan;
    ActivityResultLauncher<String> requestLocationPermissionLauncherForStartScan;

    public DevicesFragment() {
        leScanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                BluetoothDevice device = result.getDevice();
                if(device != null && getActivity() != null) {
                    updateScan(device, result.getRssi()); // already on UI thread
                }
            }
        };
        discoveryBroadcastReceiver = new BroadcastReceiver() {
            @SuppressLint("MissingPermission")
            @Override
            public void onReceive(Context context, Intent intent) {
                if(BluetoothDevice.ACTION_FOUND.equals(intent.getAction())) {
                    BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if(device.getType() != BluetoothDevice.DEVICE_TYPE_CLASSIC && getActivity() != null) {
                        getActivity().runOnUiThread(() -> updateScan(device));
                    }
                }
                if(BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(intent.getAction())) {
                    scanState = ScanState.DISCOVERY_FINISHED; // don't cancel again
                    stopScan();
                }
            }
        };
        discoveryIntentFilter = new IntentFilter();
        discoveryIntentFilter.addAction(BluetoothDevice.ACTION_FOUND);
        discoveryIntentFilter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        leScanStopCallback = this::stopScan; // w/o explicit Runnable, a new lambda would be created on each postDelayed, which would not be found again by removeCallbacks
        requestBluetoothPermissionLauncherForStartScan = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                granted -> BluetoothUtil.onPermissionsResult(this, granted, this::startScan));
        requestLocationPermissionLauncherForStartScan = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (granted) {
                        new Handler(Looper.getMainLooper()).postDelayed(this::startScan, 1); // run after onResume to avoid wrong empty-text
                    } else {
                        AlertDialog.Builder builder = new AlertDialog.Builder(getActivity());
                        builder.setTitle(getText(R.string.location_permission_title));
                        builder.setMessage(getText(R.string.location_permission_denied));
                        builder.setPositiveButton(android.R.string.ok, null);
                        builder.show();
                    }
                });
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
        if(getActivity().getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH))
            bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        listAdapter = new ArrayAdapter<BluetoothUtil.Device>(getActivity(), 0, listItems) {
            @NonNull
            @Override
            public View getView(int position, View view, @NonNull ViewGroup parent) {
                BluetoothUtil.Device device = listItems.get(position);
                if (view == null)
                    view = getActivity().getLayoutInflater().inflate(R.layout.device_list_item, parent, false);
                TextView text1 = view.findViewById(R.id.text1);
                TextView text2 = view.findViewById(R.id.text2);
                TextView profile = view.findViewById(R.id.device_profile);
                TextView rssi = view.findViewById(R.id.device_rssi);
                String deviceName = device.getName();
                if(deviceName == null || deviceName.isEmpty())
                    deviceName = getString(R.string.unnamed_device);
                text1.setText(deviceName);
                text2.setText(device.getDevice().getAddress());
                profile.setText(R.string.profile_label);
                rssi.setText(formatRssi(device.getRssi()));
                return view;
            }
        };
    }

    @Override
    public void onActivityCreated(Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);
        setListAdapter(null);
        View header = getActivity().getLayoutInflater().inflate(R.layout.device_list_header, null, false);
        View footer = getActivity().getLayoutInflater().inflate(R.layout.device_list_footer, null, false);
        dashboardStatus = header.findViewById(R.id.dashboard_status);
        dashboardDeviceName = header.findViewById(R.id.dashboard_device_name);
        dashboardDeviceAddress = header.findViewById(R.id.dashboard_device_address);
        dashboardRssi = header.findViewById(R.id.dashboard_rssi);
        dashboardMtu = header.findViewById(R.id.dashboard_mtu);
        dashboardScanState = header.findViewById(R.id.dashboard_scan_state);
        header.findViewById(R.id.dashboard_scan).setOnClickListener(v -> startScan());
        header.findViewById(R.id.dashboard_terminal).setOnClickListener(v -> openFirstTerminal());
        header.findViewById(R.id.dashboard_light).setOnClickListener(v -> openLightControl());
        header.findViewById(R.id.dashboard_commands).setOnClickListener(v -> openCommands());
        header.findViewById(R.id.dashboard_orientation).setOnClickListener(v -> openOrientation());
        footer.findViewById(R.id.dashboard_terminal_panel).setOnClickListener(v -> openFirstTerminal());
        footer.findViewById(R.id.dashboard_command_panel).setOnClickListener(v -> openCommands());
        footer.findViewById(R.id.dashboard_orientation_panel).setOnClickListener(v -> openOrientation());
        getListView().addHeaderView(header, null, false);
        getListView().addFooterView(footer, null, false);
        getListView().setDivider(new ColorDrawable(Color.TRANSPARENT));
        getListView().setDividerHeight(0);
        getListView().setSelector(new ColorDrawable(Color.TRANSPARENT));
        getListView().setCacheColorHint(Color.TRANSPARENT);
        getListView().setBackgroundColor(Color.TRANSPARENT);
        getListView().setClipToPadding(false);
        setEmptyText(getString(R.string.initializing));
        ((TextView) getListView().getEmptyView()).setTextSize(18);
        ((TextView) getListView().getEmptyView()).setTextColor(getResources().getColor(R.color.appTextSecondary));
        setListAdapter(listAdapter);
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, MenuInflater inflater) {
        inflater.inflate(R.menu.menu_devices, menu);
        this.menu = menu;
        if (bluetoothAdapter == null) {
            menu.findItem(R.id.bt_settings).setEnabled(false);
            menu.findItem(R.id.ble_scan).setEnabled(false);
        } else if(!bluetoothAdapter.isEnabled()) {
            menu.findItem(R.id.ble_scan).setEnabled(false);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        getActivity().registerReceiver(discoveryBroadcastReceiver, discoveryIntentFilter);
        if(bluetoothAdapter == null) {
            setEmptyText(getString(R.string.bluetooth_not_supported));
            updateScanState(getString(R.string.bluetooth_not_supported));
        } else if(!bluetoothAdapter.isEnabled()) {
            setEmptyText(getString(R.string.bluetooth_disabled));
            updateScanState(getString(R.string.bluetooth_disabled));
            if (menu != null) {
                listItems.clear();
                listAdapter.notifyDataSetChanged();
                menu.findItem(R.id.ble_scan).setEnabled(false);
            }
        } else {
            setEmptyText(getString(R.string.scan_hint));
            updateScanState(getString(R.string.ready));
            if (menu != null)
                menu.findItem(R.id.ble_scan).setEnabled(true);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        stopScan();
        getActivity().unregisterReceiver(discoveryBroadcastReceiver);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        menu = null;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.ble_scan) {
            startScan();
            return true;
        } else if (id == R.id.ble_scan_stop) {
            stopScan();
            return true;
        } else if (id == R.id.orientationLab) {
            stopScan();
            Fragment fragment = new OrientationFragment();
            getFragmentManager().beginTransaction().replace(R.id.fragment, fragment, "orientation").addToBackStack(null).commit();
            return true;
        } else if (id == R.id.language) {
            LanguageUtil.showLanguageDialog(this);
            return true;
        } else if (id == R.id.bt_settings) {
            Intent intent = new Intent();
            intent.setAction(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS);
            startActivity(intent);
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }

    private void startScan() {
        if(scanState != ScanState.NONE)
            return;
        ScanState nextScanState = ScanState.LE_SCAN;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if(!BluetoothUtil.hasPermissions(this, requestBluetoothPermissionLauncherForStartScan))
                return;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (getActivity().checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                scanState = ScanState.NONE;
                AlertDialog.Builder builder = new AlertDialog.Builder(getActivity());
                builder.setTitle(R.string.location_permission_title);
                builder.setMessage(R.string.location_permission_grant);
                builder.setPositiveButton(android.R.string.ok,
                        (dialog, which) -> requestLocationPermissionLauncherForStartScan.launch(Manifest.permission.ACCESS_FINE_LOCATION));
                builder.show();
                return;
            }
            LocationManager locationManager = (LocationManager) getActivity().getSystemService(Context.LOCATION_SERVICE);
            boolean         locationEnabled = false;
            try {
                locationEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            } catch(Exception ignored) {}
            try {
                locationEnabled |= locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
            } catch(Exception ignored) {}
            if(!locationEnabled)
                nextScanState = ScanState.DISCOVERY;
            // Starting with Android 6.0 a bluetooth scan requires ACCESS_COARSE_LOCATION permission, but that's not all!
            // LESCAN also needs enabled 'location services', whereas DISCOVERY works without.
            // Most users think of GPS as 'location service', but it includes more, as we see here.
            // Instead of asking the user to enable something they consider unrelated,
            // we fall back to the older API that scans for bluetooth classic _and_ LE
            // sometimes the older API returns less results or slower
        }
        BluetoothLeScanner scanner = bluetoothAdapter.getBluetoothLeScanner();
        if (scanner == null) {
            nextScanState = ScanState.DISCOVERY;
        }

        scanState = nextScanState;
        listItems.clear();
        listAdapter.notifyDataSetChanged();
        setEmptyText(getString(R.string.scanning));
        updateScanState(getString(R.string.scanning));
        if(menu != null) {
            menu.findItem(R.id.ble_scan).setVisible(false);
            menu.findItem(R.id.ble_scan_stop).setVisible(true);
        }
        if(scanState == ScanState.LE_SCAN) {
            leScanStopHandler.postDelayed(leScanStopCallback, LE_SCAN_PERIOD);
            new Thread(() -> scanner.startScan(leScanCallback), "startLeScan")
                    .start(); // start async to prevent blocking UI
        } else {
            bluetoothAdapter.startDiscovery();
        }
    }

    @SuppressLint("MissingPermission")
    private void updateScan(BluetoothDevice device) {
        updateScan(device, Integer.MIN_VALUE);
    }

    @SuppressLint("MissingPermission")
    private void updateScan(BluetoothDevice device, int rssi) {
        if(scanState == ScanState.NONE)
            return;
        BluetoothUtil.Device device2 = new BluetoothUtil.Device(device, rssi); // slow getName() only once
        int pos = Collections.binarySearch(listItems, device2);
        if (pos < 0) {
            listItems.add(-pos - 1, device2);
            listAdapter.notifyDataSetChanged();
            if(listItems.size() == 1)
                updateFeaturedDevice(device2);
        } else {
            BluetoothUtil.Device existing = listItems.get(pos);
            existing.setRssi(rssi);
            listAdapter.notifyDataSetChanged();
            if(dashboardDeviceAddress != null && existing.getDevice().getAddress().equals(dashboardDeviceAddress.getText().toString()))
                updateFeaturedDevice(existing);
        }
    }

    @SuppressLint("MissingPermission")
    private void stopScan() {
        if(scanState == ScanState.NONE)
            return;
        setEmptyText(getString(R.string.scan_empty));
        updateScanState(listItems.isEmpty() ? getString(R.string.scan_empty) : getString(R.string.ready));
        if(menu != null) {
            menu.findItem(R.id.ble_scan).setVisible(true);
            menu.findItem(R.id.ble_scan_stop).setVisible(false);
        }
        switch(scanState) {
            case LE_SCAN:
                leScanStopHandler.removeCallbacks(leScanStopCallback);
                BluetoothLeScanner scanner = bluetoothAdapter.getBluetoothLeScanner();
                if(scanner != null) {
                    scanner.stopScan(leScanCallback);
                }
                break;
            case DISCOVERY:
                bluetoothAdapter.cancelDiscovery();
                break;
            default:
                // already canceled
        }
        scanState = ScanState.NONE;

    }

    @Override
    public void onListItemClick(@NonNull ListView l, @NonNull View v, int position, long id) {
        stopScan();
        BluetoothUtil.Device device = listItems.get(position-1);
        updateFeaturedDevice(device);
        openLightControl(device);
    }

    private void openFirstTerminal() {
        if(listItems.isEmpty()) {
            android.widget.Toast.makeText(getActivity(), R.string.dashboard_no_device, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        stopScan();
        BluetoothUtil.Device device = listItems.get(0);
        updateFeaturedDevice(device);
        openTerminal(device);
    }

    private void openTerminal(BluetoothUtil.Device device) {
        Bundle args = new Bundle();
        args.putString("device", device.getDevice().getAddress());
        Fragment fragment = new TerminalFragment();
        fragment.setArguments(args);
        getFragmentManager().beginTransaction().replace(R.id.fragment, fragment, "terminal").addToBackStack(null).commit();
    }

    private void openCommands() {
        stopScan();
        Fragment fragment = new QuickSendFragment();
        getFragmentManager().beginTransaction().replace(R.id.fragment, fragment, "quick_send").addToBackStack(null).commit();
    }

    private void openLightControl() {
        stopScan();
        Fragment fragment = new LightControlFragment();
        getFragmentManager().beginTransaction().replace(R.id.fragment, fragment, "light_control").addToBackStack(null).commit();
    }

    private void openLightControl(BluetoothUtil.Device device) {
        stopScan();
        Bundle args = new Bundle();
        args.putString("device", device.getDevice().getAddress());
        Fragment fragment = new LightControlFragment();
        fragment.setArguments(args);
        getFragmentManager().beginTransaction().replace(R.id.fragment, fragment, "light_control").addToBackStack(null).commit();
    }

    private void openOrientation() {
        stopScan();
        Fragment fragment = new OrientationFragment();
        getFragmentManager().beginTransaction().replace(R.id.fragment, fragment, "orientation").addToBackStack(null).commit();
    }

    private void updateFeaturedDevice(BluetoothUtil.Device device) {
        if(dashboardStatus == null)
            return;
        String deviceName = device.getName();
        if(deviceName == null || deviceName.isEmpty())
            deviceName = getString(R.string.unnamed_device);
        dashboardStatus.setText(R.string.ready);
        dashboardStatus.setBackgroundResource(R.drawable.tech_chip_ready);
        dashboardDeviceName.setText(deviceName);
        dashboardDeviceAddress.setText(device.getDevice().getAddress());
        dashboardRssi.setText(formatRssi(device.getRssi()));
        dashboardMtu.setText("--");
    }

    private void updateScanState(String text) {
        if(dashboardScanState != null)
            dashboardScanState.setText(text);
    }

    private String formatRssi(int rssi) {
        return rssi == Integer.MIN_VALUE ? "-- dBm" : rssi + " dBm";
    }
}
