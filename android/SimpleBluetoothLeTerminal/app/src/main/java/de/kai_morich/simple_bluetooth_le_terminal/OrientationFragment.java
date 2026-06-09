package de.kai_morich.simple_bluetooth_le_terminal;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

public class OrientationFragment extends Fragment implements SensorEventListener {

    private SensorManager sensorManager;
    private Sensor rotationVectorSensor;
    private Sensor geomagneticRotationVectorSensor;
    private Sensor accelerometerSensor;
    private Sensor magneticSensor;

    private TextView sourceText;
    private TextView statusText;
    private TextView azimuthText;
    private TextView pitchText;
    private TextView rollText;
    private TextView accelText;
    private TextView vectorText;
    private OrientationVisualView visualView;

    private final float[] rotationMatrix = new float[9];
    private final float[] orientation = new float[3];
    private final float[] accelerometer = new float[3];
    private final float[] magnetometer = new float[3];
    private boolean hasAccelerometer;
    private boolean hasMagnetometer;
    private boolean useRotationVector;
    private boolean useAccelerometerOnly;
    private long lastUiUpdate;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_orientation, container, false);
        sourceText = view.findViewById(R.id.orientation_source);
        statusText = view.findViewById(R.id.orientation_status);
        azimuthText = view.findViewById(R.id.orientation_azimuth);
        pitchText = view.findViewById(R.id.orientation_pitch);
        rollText = view.findViewById(R.id.orientation_roll);
        accelText = view.findViewById(R.id.orientation_accel);
        vectorText = view.findViewById(R.id.orientation_vector);
        visualView = view.findViewById(R.id.orientation_visual);
        sensorManager = (SensorManager) requireActivity().getSystemService(Context.SENSOR_SERVICE);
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
    public void onResume() {
        super.onResume();
        registerSensors();
    }

    @Override
    public void onPause() {
        sensorManager.unregisterListener(this);
        super.onPause();
    }

    private void registerSensors() {
        hasAccelerometer = false;
        hasMagnetometer = false;
        useRotationVector = false;
        useAccelerometerOnly = false;
        rotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        geomagneticRotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR);
        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        magneticSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);

        boolean registered = false;
        if(rotationVectorSensor != null) {
            registered = sensorManager.registerListener(this, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI);
            setSensorSource(getString(R.string.orientation_rotation_vector));
            useRotationVector = true;
        } else if(geomagneticRotationVectorSensor != null) {
            registered = sensorManager.registerListener(this, geomagneticRotationVectorSensor, SensorManager.SENSOR_DELAY_UI);
            setSensorSource(getString(R.string.orientation_geomagnetic_vector));
            useRotationVector = true;
        } else if(accelerometerSensor != null && magneticSensor != null) {
            boolean accel = sensorManager.registerListener(this, accelerometerSensor, SensorManager.SENSOR_DELAY_UI);
            boolean mag = sensorManager.registerListener(this, magneticSensor, SensorManager.SENSOR_DELAY_UI);
            registered = accel && mag;
            setSensorSource(getString(R.string.orientation_accel_magnetic));
        } else if(accelerometerSensor != null) {
            registered = sensorManager.registerListener(this, accelerometerSensor, SensorManager.SENSOR_DELAY_UI);
            setSensorSource(getString(R.string.orientation_accel_only));
            useAccelerometerOnly = true;
        }

        if(useRotationVector && accelerometerSensor != null)
            sensorManager.registerListener(this, accelerometerSensor, SensorManager.SENSOR_DELAY_UI);

        if(!registered) {
            statusText.setText(R.string.orientation_unavailable);
            statusText.setBackgroundResource(R.drawable.tech_chip_offline);
            sourceText.setText(R.string.orientation_unavailable);
        } else {
            statusText.setText(R.string.orientation_live);
            statusText.setBackgroundResource(R.drawable.tech_chip_ready);
        }
    }

    private void setSensorSource(String source) {
        sourceText.setText(getString(R.string.orientation_source, source));
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        int type = event.sensor.getType();
        if(type == Sensor.TYPE_ROTATION_VECTOR || type == Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) {
            if(shouldSkipUiUpdate())
                return;
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
            updateFromRotationMatrix();
            return;
        }

        if(type == Sensor.TYPE_ACCELEROMETER) {
            lowPass(event.values, accelerometer);
            hasAccelerometer = true;
            if(useRotationVector)
                return;
            if(useAccelerometerOnly) {
                if(!shouldSkipUiUpdate())
                    updateFromAccelerometerOnly();
                return;
            }
        } else if(type == Sensor.TYPE_MAGNETIC_FIELD) {
            lowPass(event.values, magnetometer);
            hasMagnetometer = true;
        }

        if(!hasAccelerometer || !hasMagnetometer || shouldSkipUiUpdate())
            return;
        if(SensorManager.getRotationMatrix(rotationMatrix, null, accelerometer, magnetometer))
            updateFromRotationMatrix();
    }

    private boolean shouldSkipUiUpdate() {
        long now = System.currentTimeMillis();
        if(now - lastUiUpdate < 35)
            return true;
        lastUiUpdate = now;
        return false;
    }

    private void updateFromRotationMatrix() {
        SensorManager.getOrientation(rotationMatrix, orientation);
        float azimuth = normalizeDegrees((float)Math.toDegrees(orientation[0]));
        float pitch = (float)Math.toDegrees(orientation[1]);
        float roll = (float)Math.toDegrees(orientation[2]);
        updateUi(azimuth, pitch, roll);
    }

    private void updateFromAccelerometerOnly() {
        float x = accelerometer[0];
        float y = accelerometer[1];
        float z = accelerometer[2];
        float pitch = (float)Math.toDegrees(Math.atan2(-x, Math.sqrt(y * y + z * z)));
        float roll = (float)Math.toDegrees(Math.atan2(y, z));
        updateUi(0, pitch, roll);
    }

    private void updateUi(float azimuth, float pitch, float roll) {
        azimuthText.setText(getString(R.string.azimuth_value, azimuth));
        pitchText.setText(getString(R.string.pitch_value, pitch));
        rollText.setText(getString(R.string.roll_value, roll));
        accelText.setText(getString(R.string.accel_value, accelerometer[0], accelerometer[1], accelerometer[2]));
        vectorText.setText(getString(R.string.vector_value, azimuth, pitch, roll));
        visualView.setOrientation(azimuth, pitch, roll);
    }

    private float normalizeDegrees(float degrees) {
        degrees %= 360f;
        if(degrees < 0)
            degrees += 360f;
        return degrees;
    }

    private void lowPass(float[] input, float[] output) {
        final float alpha = 0.18f;
        if(output[0] == 0 && output[1] == 0 && output[2] == 0) {
            System.arraycopy(input, 0, output, 0, Math.min(input.length, output.length));
            return;
        }
        for(int i = 0; i < Math.min(input.length, output.length); i++)
            output[i] = output[i] + alpha * (input[i] - output[i]);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // The current visual only needs the latest fused orientation values.
    }
}
