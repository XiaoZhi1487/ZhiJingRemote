package com.zhijing.remote;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import io.dronefleet.mavlink.common.MavCmd;

/**
 * 玻璃清洁机器人手机操控端（UI 层）。
 * 通信与协议细节都在 {@link MavlinkLink}，本类只负责界面与用户意图。
 */
public class MainActivity extends AppCompatActivity implements MavlinkLink.Listener {

    private static final String PREFS = "zhijing_prefs";
    private static final String KEY_HOST = "host";
    private static final String KEY_PORT = "port";
    private static final long HEARTBEAT_TIMEOUT_MS = 3000;
    private static final int LOG_MAX_CHARS = 10000;
    private static final int DEFAULT_PORT = 5760;

    private MavlinkLink link;
    private Telemetry telemetry;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss", Locale.US);

    // UI 控件
    private EditText etHost, etPort;
    private Button btnConnect;
    private TextView tvConnStatus, tvTelemetry, tvChannels, tvLog, tvLinkInfo;
    private Button btnArm, btnDisarm, btnModeManual, btnModeHold;
    private Button btnPump, btnBrush, btnObstacle, btnPreAdsorb;
    private JoystickView stickSteer, stickThrottle;
    private AttitudeView attitudeView;
    private BatteryView batteryView;

    private boolean lowVoltageWarned = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 操控期间不允许熄屏：屏幕一黑就失去对机器人的观察
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        link = new MavlinkLink(ui, this);
        telemetry = link.getTelemetry();

        bindViews();
        restoreEndpoint();
        bindListeners();
        // 未连接时禁用所有操控控件（安全默认）
        setControlsEnabled(false);
        renderAuxButtons();
        updateChannelText();
        // 定时刷新状态与遥测显示
        ui.post(statusRefresher);
    }

    private void bindViews() {
        etHost = findViewById(R.id.etHost);
        etPort = findViewById(R.id.etPort);
        btnConnect = findViewById(R.id.btnConnect);
        tvConnStatus = findViewById(R.id.tvConnStatus);
        tvTelemetry = findViewById(R.id.tvTelemetry);
        tvChannels = findViewById(R.id.tvChannels);
        tvLog = findViewById(R.id.tvLog);
        tvLinkInfo = findViewById(R.id.tvLinkInfo);
        btnArm = findViewById(R.id.btnArm);
        btnDisarm = findViewById(R.id.btnDisarm);
        btnModeManual = findViewById(R.id.btnModeManual);
        btnModeHold = findViewById(R.id.btnModeHold);
        btnPump = findViewById(R.id.btnPump);
        btnBrush = findViewById(R.id.btnBrush);
        btnObstacle = findViewById(R.id.btnObstacle);
        btnPreAdsorb = findViewById(R.id.btnPreAdsorb);
        stickSteer = findViewById(R.id.stickSteer);
        stickThrottle = findViewById(R.id.stickThrottle);
        attitudeView = findViewById(R.id.attitudeView);
        batteryView = findViewById(R.id.batteryView);
    }

    private void bindListeners() {
        // 连接 / 断开（连接过程中点击即取消）
        btnConnect.setOnClickListener(v -> {
            if (link.isBusy()) {
                link.disconnect();
            } else {
                startConnect();
            }
        });

        // 左摇杆：CH1 转向
        stickSteer.setAxisMode(JoystickView.AXIS_HORIZONTAL);
        stickSteer.setJoystickListener((dx, dy) -> {
            link.setSteer(Pwm.fromStick(dx));
            updateChannelText();
        });

        // 右摇杆：CH3 前进/后退
        stickThrottle.setAxisMode(JoystickView.AXIS_VERTICAL);
        stickThrottle.setJoystickListener((dx, dy) -> {
            link.setThrottle(Pwm.fromStick(dy));
            updateChannelText();
        });

        // 辅助通道开关
        btnPump.setOnClickListener(v -> {
            link.setPump(!link.isPumpOn());
            renderAuxButtons();
            updateChannelText();
        });
        btnBrush.setOnClickListener(v -> {
            link.setBrush(!link.isBrushOn());
            renderAuxButtons();
            updateChannelText();
        });
        btnObstacle.setOnClickListener(v -> {
            link.setCh7(!link.isCh7On());
            renderAuxButtons();
            updateChannelText();
        });
        btnPreAdsorb.setOnClickListener(v -> {
            link.setCh8(!link.isCh8On());
            renderAuxButtons();
            updateChannelText();
        });

        // 命令按钮（解锁需二次确认）
        btnArm.setOnClickListener(v -> confirmArm());
        btnDisarm.setOnClickListener(v -> sendCommand(
                MavCmd.MAV_CMD_COMPONENT_ARM_DISARM, 0f, 0f, 0f, 0f, 0f, 0f, 0f, "上锁"));
        btnModeManual.setOnClickListener(v -> sendCommand(
                MavCmd.MAV_CMD_DO_SET_MODE, 1f, 0f, 0f, 0f, 0f, 0f, 0f, "切 MANUAL"));
        btnModeHold.setOnClickListener(v -> sendCommand(
                MavCmd.MAV_CMD_DO_SET_MODE, 1f, 4f, 0f, 0f, 0f, 0f, 0f, "切 HOLD"));
    }

    /** 解锁前的安全确认对话框 */
    private void confirmArm() {
        if (!link.isConnected()) {
            appendLog(getString(R.string.log_not_connected));
            return;
        }
        if (!link.isHeartbeatFresh(HEARTBEAT_TIMEOUT_MS)) {
            appendLog(getString(R.string.log_stale_heartbeat));
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_arm_title)
                .setMessage(R.string.dialog_arm_message)
                .setPositiveButton(R.string.dialog_arm_confirm, (d, w) -> sendCommand(
                        MavCmd.MAV_CMD_COMPONENT_ARM_DISARM, 1f, 0f, 0f, 0f, 0f, 0f, 0f, "解锁"))
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    private void startConnect() {
        String host = etHost.getText().toString().trim();
        String portStr = etPort.getText().toString().trim();
        if (host.isEmpty() || portStr.isEmpty()) {
            appendLog(getString(R.string.log_endpoint_empty));
            return;
        }
        int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException e) {
            appendLog(getString(R.string.log_port_invalid));
            return;
        }
        if (port < 1 || port > 65535) {
            appendLog(getString(R.string.log_port_invalid));
            return;
        }
        saveEndpoint(host, port);

        btnConnect.setText(R.string.action_cancel_connect);
        appendLog(getString(R.string.log_connecting, host, port));
        link.connect(host, port);
    }

    private void sendCommand(MavCmd cmd, float p1, float p2, float p3, float p4,
                             float p5, float p6, float p7, String desc) {
        if (!link.isConnected()) {
            appendLog(getString(R.string.log_not_connected));
            return;
        }
        if (!link.isHeartbeatFresh(HEARTBEAT_TIMEOUT_MS)) {
            appendLog(getString(R.string.log_stale_heartbeat));
            return;
        }
        link.sendCommand(cmd, new float[]{p1, p2, p3, p4, p5, p6, p7}, desc);
    }

    /** 统一启用/禁用操控控件（未连接时全部置灰，避免误操作） */
    private void setControlsEnabled(boolean enabled) {
        stickSteer.setEnabled(enabled);
        stickThrottle.setEnabled(enabled);
        btnPump.setEnabled(enabled);
        btnBrush.setEnabled(enabled);
        btnObstacle.setEnabled(enabled);
        btnPreAdsorb.setEnabled(enabled);
        btnArm.setEnabled(enabled);
        btnDisarm.setEnabled(enabled);
        btnModeManual.setEnabled(enabled);
        btnModeHold.setEnabled(enabled);
    }

    // ==================== MavlinkLink.Listener（均在主线程） ====================

    @Override
    public void onConnected(String endpoint) {
        btnConnect.setText(R.string.action_disconnect);
        btnConnect.setEnabled(true);
        setControlsEnabled(true);
        lowVoltageWarned = false;
        renderAuxButtons();
        updateChannelText();
        appendLog(getString(R.string.log_connected, endpoint));
    }

    @Override
    public void onConnectFailed(String message) {
        btnConnect.setText(R.string.action_connect);
        btnConnect.setEnabled(true);
        setControlsEnabled(false);
        appendLog(message);
    }

    @Override
    public void onDisconnected() {
        btnConnect.setText(R.string.action_connect);
        btnConnect.setEnabled(true);
        setControlsEnabled(false);
        resetSticks();
        renderAuxButtons();
        updateChannelText();
    }

    @Override
    public void onLinkLost(String message) {
        btnConnect.setText(R.string.action_connect);
        btnConnect.setEnabled(true);
        setControlsEnabled(false);
        appendLog(message);
    }

    @Override
    public void onChannelsReset() {
        resetSticks();
        renderAuxButtons();
        updateChannelText();
    }

    @Override
    public void onLog(String message) {
        appendLog(message);
    }

    // ==================== 界面刷新 ====================

    private void resetSticks() {
        stickSteer.reset();
        stickThrottle.reset();
    }

    private void renderAuxButtons() {
        btnPump.setText(link.isPumpOn() ? R.string.btn_pump_on : R.string.btn_pump_off);
        btnBrush.setText(link.isBrushOn() ? R.string.btn_brush_on : R.string.btn_brush_off);
        btnObstacle.setText(link.isCh7On() ? R.string.btn_obstacle_on : R.string.btn_obstacle_off);
        btnPreAdsorb.setText(link.isCh8On() ? R.string.btn_adsorb_on : R.string.btn_adsorb_off);
    }

    private void updateChannelText() {
        tvChannels.setText(getString(R.string.fmt_channel_line,
                link.getSteer(), link.getThrottle(),
                link.getPump(), link.getBrush(), link.getCh7(), link.getCh8()));
    }

    /** 周期性刷新连接状态与遥测显示 */
    private final Runnable statusRefresher = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            ui.postDelayed(this, 500);
        }
    };

    private void refreshStatus() {
        String na = getString(R.string.value_na);
        Integer rssi = WifiSignal.readDbm(getApplicationContext());
        String rssiText = rssi == null ? na : getString(R.string.fmt_wifi_dbm, rssi);
        String rateText = telemetry.heartbeatRateText(na);

        if (link.isConnected()) {
            boolean fresh = link.isHeartbeatFresh(HEARTBEAT_TIMEOUT_MS);
            tvConnStatus.setTextColor(fresh ? 0xFF2E7D32 : 0xFFFB8C00);
            tvConnStatus.setText(fresh
                    ? R.string.status_connected_ok : R.string.status_connected_no_heartbeat);

            String voltageText = telemetry.voltageMv > 0
                    ? getString(R.string.fmt_volts, telemetry.voltageMv / 1000.0) : na;
            StringBuilder sb = new StringBuilder();
            sb.append(getString(R.string.fmt_armed_state,
                    getString(telemetry.armed ? R.string.armed_yes : R.string.armed_no))).append('\n');
            sb.append(getString(R.string.fmt_mode, MavTexts.modeName(telemetry.customMode))).append('\n');
            sb.append(getString(R.string.fmt_voltage, voltageText)).append('\n');
            sb.append(getString(R.string.fmt_attitude,
                    telemetry.rollDeg, telemetry.pitchDeg, telemetry.yawDeg)).append('\n');
            sb.append(getString(R.string.fmt_vfr,
                    telemetry.vfrAltitude, telemetry.vfrSpeed, telemetry.vfrHeading));
            tvTelemetry.setText(sb.toString());

            long lastHb = telemetry.lastHeartbeatMs;
            String agoText = lastHb == 0 ? na
                    : getString(R.string.fmt_ago, System.currentTimeMillis() - lastHb);
            tvLinkInfo.setText(getString(R.string.fmt_link_info, rssiText, rateText, agoText));

            attitudeView.setHasData(telemetry.attitudeSeen);
            attitudeView.setRollPitch(telemetry.rollDeg, telemetry.pitchDeg);
            batteryView.setVoltage(telemetry.voltageMv > 0 ? telemetry.voltageMv / 1000f : -1f);
            checkLowVoltage();
        } else {
            tvConnStatus.setTextColor(0xFFE53935);
            tvConnStatus.setText(R.string.status_not_connected);
            tvTelemetry.setText(R.string.telemetry_waiting);
            tvLinkInfo.setText(getString(R.string.fmt_link_info_short, rssiText, na));
            attitudeView.setHasData(false);
            batteryView.setVoltage(-1f);
        }
    }

    private void checkLowVoltage() {
        if (lowVoltageWarned || batteryView.getLevel() != BatteryMath.Level.CRITICAL) {
            return;
        }
        lowVoltageWarned = true;
        String text = getString(R.string.low_voltage_warning,
                getString(R.string.fmt_volts, batteryView.getVoltage()));
        appendLog(text);
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void appendLog(String message) {
        String ts = timeFormat.format(new Date());
        tvLog.append("[" + ts + "] " + message + "\n");
        // 控制日志条数，避免无限增长
        int excess = tvLog.length() - LOG_MAX_CHARS;
        if (excess > 0) {
            tvLog.getEditableText().delete(0, excess);
        }
    }

    // ==================== 端点持久化 ====================

    private void restoreEndpoint() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        etHost.setText(prefs.getString(KEY_HOST, getString(R.string.default_host)));
        etPort.setText(String.valueOf(prefs.getInt(KEY_PORT, DEFAULT_PORT)));
    }

    private void saveEndpoint(String host, int port) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_HOST, host)
                .putInt(KEY_PORT, port)
                .apply();
    }

    // ==================== 生命周期 ====================

    @Override
    protected void onStop() {
        super.onStop();
        // 切到后台时把机器人置于静止状态：屏幕看不见时不该继续毛刷/气泵/前进
        if (link != null && link.isConnected()) {
            link.resetChannels();
            resetSticks();
            renderAuxButtons();
            updateChannelText();
            appendLog(getString(R.string.log_background_safe));
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacks(statusRefresher);
        // 退出前断开连接，让飞控 failsafe 接管
        if (link != null) {
            link.shutdown();
        }
    }
}
