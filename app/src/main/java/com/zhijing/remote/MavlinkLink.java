package com.zhijing.remote;

import android.os.Handler;
import android.util.Log;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.dronefleet.mavlink.MavlinkConnection;
import io.dronefleet.mavlink.MavlinkMessage;
import io.dronefleet.mavlink.common.Attitude;
import io.dronefleet.mavlink.common.CommandAck;
import io.dronefleet.mavlink.common.CommandLong;
import io.dronefleet.mavlink.common.MavCmd;
import io.dronefleet.mavlink.common.MavResult;
import io.dronefleet.mavlink.common.RcChannelsOverride;
import io.dronefleet.mavlink.common.Statustext;
import io.dronefleet.mavlink.common.SysStatus;
import io.dronefleet.mavlink.common.VfrHud;
import io.dronefleet.mavlink.minimal.Heartbeat;
import io.dronefleet.mavlink.minimal.MavAutopilot;
import io.dronefleet.mavlink.minimal.MavModeFlag;
import io.dronefleet.mavlink.minimal.MavState;
import io.dronefleet.mavlink.minimal.MavType;

/**
 * MAVLink 链路层：连接管理、收发线程、通道状态、命令重试、心跳看门狗。
 * 与 UI 解耦，所有回调都投递到构造时传入的 Handler 所在线程（主线程）。
 * <p>
 * 通信链路：手机连 ESP32 DroneBridge WiFi → TCP 飞控侧 192.168.2.1:5760。
 */
public final class MavlinkLink {

    private static final String TAG = "ZhiJingRemote";

    // 地面站（本 App）标识
    private static final int GCS_SYS_ID = 255;
    private static final int GCS_COMP_ID = 0;
    // 飞控标识
    private static final int FC_SYS_ID = 1;
    private static final int FC_COMP_ID = 1;

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int SEND_PERIOD_MS = 100;
    private static final int CMD_RETRY_MS = 1000;
    /** 首发 + 3 次重发 */
    private static final int CMD_MAX_SENDS = 4;
    /** 心跳超时：超过该时长没有心跳即判定失联并降级 */
    private static final long HEARTBEAT_TIMEOUT_MS = 3000;

    public static final int STATE_IDLE = 0;
    public static final int STATE_CONNECTING = 1;
    public static final int STATE_CONNECTED = 2;

    /** 状态回调，全部在主线程执行 */
    public interface Listener {
        void onConnected(String endpoint);

        void onConnectFailed(String message);

        void onDisconnected();

        void onLinkLost(String message);

        /** 通道被强制归零（失联/后台），UI 需要同步显示 */
        void onChannelsReset();

        void onLog(String message);
    }

    private final Handler ui;
    private final Listener listener;
    private final Telemetry telemetry = new Telemetry();

    /** 保护 state/session/socket/connection 的状态迁移，避免连接与断开互相踩踏 */
    private final Object lifeLock = new Object();
    private final AtomicInteger state = new AtomicInteger(STATE_IDLE);
    /** 每次连接/断开自增，旧线程发现 session 不匹配后静默退出 */
    private final AtomicInteger session = new AtomicInteger();

    private volatile MavlinkConnection connection;
    private volatile Socket socket;
    private volatile String currentHost = "";
    private volatile long connectedAtMs = 0;

    // 通道值（UI 线程写、发送线程读）
    private volatile int steer = Pwm.CENTER;
    private volatile int throttle = Pwm.CENTER;
    private volatile int pump = Pwm.OFF;
    private volatile int brush = Pwm.OFF;
    private volatile int ch7 = Pwm.OFF;
    private volatile int ch8 = Pwm.OFF;

    private volatile boolean heartbeatLost = false;

    /** 待回执命令队列，仅发送线程消费，其余线程加锁追加 */
    private final List<PendingCommand> pending = new ArrayList<>();

    public MavlinkLink(Handler ui, Listener listener) {
        this.ui = ui;
        this.listener = listener;
    }

    public Telemetry getTelemetry() {
        return telemetry;
    }

    public boolean isConnected() {
        return state.get() == STATE_CONNECTED;
    }

    public boolean isBusy() {
        return state.get() != STATE_IDLE;
    }

    // ==================== 连接管理 ====================

    /** 建立连接（网络操作全部在后台线程） */
    public void connect(final String host, final int port) {
        if (isBusy()) {
            return;
        }
        final int mySession;
        synchronized (lifeLock) {
            mySession = session.incrementAndGet();
            state.set(STATE_CONNECTING);
            currentHost = host;
            telemetry.reset();
            heartbeatLost = false;
            resetChannelsInternal();
            synchronized (pending) {
                pending.clear();
            }
        }

        new Thread(() -> {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
                if (session.get() != mySession) {
                    closeQuietly(s);
                    return;
                }
                MavlinkConnection conn =
                        MavlinkConnection.create(s.getInputStream(), s.getOutputStream());
                synchronized (lifeLock) {
                    // 提交连接前最后确认一次没有被取消
                    if (session.get() != mySession) {
                        closeQuietly(s);
                        return;
                    }
                    socket = s;
                    connection = conn;
                    connectedAtMs = System.currentTimeMillis();
                    state.set(STATE_CONNECTED);
                }
                post(() -> listener.onConnected(host + ":" + port));
                log("已连接飞控 " + host + ":" + port);

                requestTelemetryRates();
                new Thread(() -> receiveLoop(mySession, conn), "mav-recv").start();
                sendLoop(mySession, conn);
            } catch (Exception e) {
                closeQuietly(s);
                if (session.get() != mySession) {
                    return; // 用户取消或已断开，无需上报
                }
                synchronized (lifeLock) {
                    if (session.get() != mySession) {
                        return;
                    }
                    state.set(STATE_IDLE);
                }
                final String msg = "连接失败: " + friendlyError(host, e);
                post(() -> listener.onConnectFailed(msg));
                Log.e(TAG, "connect", e);
            }
        }, "mav-connect").start();
    }

    /** 主动断开（连接中也可用来取消） */
    public void disconnect() {
        final boolean wasActive;
        synchronized (lifeLock) {
            wasActive = state.getAndSet(STATE_IDLE) != STATE_IDLE;
            session.incrementAndGet();
            closeQuietly(socket);
            socket = null;
            connection = null;
        }
        resetChannelsInternal();
        synchronized (pending) {
            pending.clear();
        }
        if (wasActive) {
            post(listener::onDisconnected);
        }
    }

    /** 停止一切后台活动（Activity 销毁时调用） */
    public void shutdown() {
        disconnect();
    }

    private void handleLinkLoss(int mySession, String reason) {
        synchronized (lifeLock) {
            if (session.get() != mySession) {
                return; // 已被主动断开或被新连接接管
            }
            if (state.getAndSet(STATE_IDLE) == STATE_IDLE) {
                return;
            }
            session.incrementAndGet();
            closeQuietly(socket);
            socket = null;
            connection = null;
        }
        resetChannelsInternal();
        synchronized (pending) {
            pending.clear();
        }
        post(() -> {
            listener.onLinkLost(reason);
            listener.onChannelsReset();
        });
    }

    // ==================== 收发线程 ====================

    private void receiveLoop(int mySession, MavlinkConnection conn) {
        try {
            MavlinkMessage msg;
            while (session.get() == mySession && (msg = conn.next()) != null) {
                Object p = msg.getPayload();
                if (p instanceof Heartbeat) {
                    handleHeartbeat((Heartbeat) p);
                } else if (p instanceof Statustext) {
                    log("[飞控] " + ((Statustext) p).text());
                } else if (p instanceof CommandAck) {
                    handleCommandAck((CommandAck) p);
                } else if (p instanceof SysStatus) {
                    telemetry.acceptSysStatus(((SysStatus) p).voltageBattery());
                } else if (p instanceof Attitude) {
                    Attitude a = (Attitude) p;
                    telemetry.acceptAttitude(
                            (float) Math.toDegrees(a.roll()),
                            (float) Math.toDegrees(a.pitch()),
                            (float) Math.toDegrees(a.yaw()));
                } else if (p instanceof VfrHud) {
                    VfrHud v = (VfrHud) p;
                    telemetry.acceptVfrHud(v.alt(), v.groundspeed(), v.heading());
                }
            }
        } catch (Exception e) {
            if (session.get() == mySession) {
                Log.e(TAG, "receive", e);
                handleLinkLoss(mySession, "接收中断: " + friendlyError(currentHost, e));
            }
        }
    }

    /** 发送线程：1Hz 心跳 + 10Hz RC override + 命令重发 + 心跳看门狗 */
    private void sendLoop(int mySession, MavlinkConnection conn) {
        try {
            int tick = 0;
            while (session.get() == mySession && state.get() == STATE_CONNECTED) {
                if (tick % 10 == 0) {
                    sendHeartbeat(conn);
                }
                sendRcOverride(conn);
                flushPendingCommands(conn);
                // 3s 还没收到姿态，说明数据流没打开，补发一次请求
                if (tick == 30 && !telemetry.attitudeSeen) {
                    requestTelemetryRates();
                }
                checkHeartbeatWatchdog();
                tick++;
                Thread.sleep(SEND_PERIOD_MS);
            }
        } catch (Exception e) {
            if (session.get() == mySession) {
                Log.e(TAG, "send", e);
                handleLinkLoss(mySession, "发送中断: " + friendlyError(currentHost, e));
            }
        }
    }

    private void sendHeartbeat(MavlinkConnection conn) throws IOException {
        Heartbeat hb = Heartbeat.builder()
                .type(MavType.MAV_TYPE_GCS)
                .autopilot(MavAutopilot.MAV_AUTOPILOT_INVALID)
                .systemStatus(MavState.MAV_STATE_ACTIVE)
                .mavlinkVersion(3) // MAVLink 2
                .build();
        conn.send2(GCS_SYS_ID, GCS_COMP_ID, hb);
    }

    private void sendRcOverride(MavlinkConnection conn) throws IOException {
        RcChannelsOverride rc = RcChannelsOverride.builder()
                .targetSystem(FC_SYS_ID)
                .targetComponent(FC_COMP_ID)
                .chan1Raw(steer)
                .chan2Raw(Pwm.CENTER)
                .chan3Raw(throttle)
                .chan4Raw(Pwm.CENTER)
                .chan5Raw(pump)
                .chan6Raw(brush)
                .chan7Raw(ch7)
                .chan8Raw(ch8)
                // 未使用的通道必须显式声明“忽略”（UINT16_MAX），否则会被固件当成强制 0
                .chan9Raw(Pwm.IGNORE)
                .chan10Raw(Pwm.IGNORE)
                .chan11Raw(Pwm.IGNORE)
                .chan12Raw(Pwm.IGNORE)
                .chan13Raw(Pwm.IGNORE)
                .chan14Raw(Pwm.IGNORE)
                .chan15Raw(Pwm.IGNORE)
                .chan16Raw(Pwm.IGNORE)
                .chan17Raw(Pwm.IGNORE)
                .chan18Raw(Pwm.IGNORE)
                .build();
        conn.send2(GCS_SYS_ID, GCS_COMP_ID, rc);
    }

    /**
     * 请求遥测数据流。不请求的话，姿态/电压是否上报完全取决于飞控 SR*_ 参数默认值
     * （多数为 0），界面上就一直是 N/A。
     */
    private void requestTelemetryRates() {
        MavlinkConnection conn = connection;
        if (conn == null) {
            return;
        }
        sendMessageInterval(conn, 30, 200000);  // ATTITUDE 5Hz
        sendMessageInterval(conn, 1, 1000000);  // SYS_STATUS 1Hz
        sendMessageInterval(conn, 74, 500000);  // VFR_HUD 2Hz
    }

    private void sendMessageInterval(MavlinkConnection conn, int messageId, int intervalUs) {
        try {
            conn.send2(GCS_SYS_ID, GCS_COMP_ID, CommandLong.builder()
                    .targetSystem(FC_SYS_ID)
                    .targetComponent(FC_COMP_ID)
                    .command(MavCmd.MAV_CMD_SET_MESSAGE_INTERVAL)
                    .confirmation(0)
                    .param1(messageId)
                    .param2(intervalUs)
                    .build());
        } catch (Exception e) {
            Log.w(TAG, "request interval failed: " + messageId, e);
        }
    }

    /** 心跳看门狗：失联即回中并关闭辅助通道，避免机器人带着旧指令继续动作 */
    private void checkHeartbeatWatchdog() {
        long reference = telemetry.lastHeartbeatMs > 0 ? telemetry.lastHeartbeatMs : connectedAtMs;
        long silentMs = System.currentTimeMillis() - reference;
        if (silentMs > HEARTBEAT_TIMEOUT_MS) {
            if (!heartbeatLost) {
                heartbeatLost = true;
                resetChannelsInternal();
                log("超过 " + (HEARTBEAT_TIMEOUT_MS / 1000) + " 秒未收到飞控心跳，已自动回中并关闭辅助通道");
                post(listener::onChannelsReset);
            }
        } else if (heartbeatLost) {
            heartbeatLost = false;
            log("心跳恢复");
        }
    }

    private void handleHeartbeat(Heartbeat hb) {
        boolean armedState = hb.baseMode().flagsEnabled(MavModeFlag.MAV_MODE_FLAG_SAFETY_ARMED);
        telemetry.acceptHeartbeat(System.currentTimeMillis(), armedState, hb.customMode());
    }

    // ==================== 命令 ====================

    /**
     * 发送 COMMAND_LONG。按 MAVLink 命令协议实现重发：
     * 1 秒未收到 COMMAND_ACK 就以递增的 confirmation 重发，最多 {@link #CMD_MAX_SENDS} 次。
     *
     * @param params 长度必须为 7（param1~param7）
     */
    public void sendCommand(MavCmd cmd, float[] params, String desc) {
        if (!isConnected()) {
            log("未连接，无法发送命令: " + desc);
            return;
        }
        PendingCommand pc = new PendingCommand(cmd, params.clone(), desc);
        synchronized (pending) {
            // 同一条命令只保留最后一次请求，避免重复堆积
            for (Iterator<PendingCommand> it = pending.iterator(); it.hasNext(); ) {
                if (it.next().command == cmd) {
                    it.remove();
                }
            }
            pending.add(pc);
        }
        log("已发送命令: " + desc);
    }

    private void flushPendingCommands(MavlinkConnection conn) throws IOException {
        long now = System.currentTimeMillis();
        List<PendingCommand> due = null;
        synchronized (pending) {
            for (Iterator<PendingCommand> it = pending.iterator(); it.hasNext(); ) {
                PendingCommand pc = it.next();
                if (now < pc.nextSendAtMs) {
                    continue;
                }
                if (pc.sends >= CMD_MAX_SENDS) {
                    it.remove();
                    final String desc = pc.desc;
                    post(() -> listener.onLog("命令无回执（已重试 " + CMD_MAX_SENDS + " 次）: " + desc));
                    continue;
                }
                pc.sends++;
                pc.nextSendAtMs = now + CMD_RETRY_MS;
                if (due == null) {
                    due = new ArrayList<>(2);
                }
                due.add(pc);
            }
        }
        if (due == null) {
            return;
        }
        for (PendingCommand pc : due) {
            conn.send2(GCS_SYS_ID, GCS_COMP_ID, CommandLong.builder()
                    .targetSystem(FC_SYS_ID)
                    .targetComponent(FC_COMP_ID)
                    .command(pc.command)
                    .confirmation(pc.sends - 1)
                    .param1(pc.params[0])
                    .param2(pc.params[1])
                    .param3(pc.params[2])
                    .param4(pc.params[3])
                    .param5(pc.params[4])
                    .param6(pc.params[5])
                    .param7(pc.params[6])
                    .build());
        }
    }

    private void handleCommandAck(CommandAck ack) {
        MavCmd cmd = ack.command() != null ? ack.command().entry() : null;
        MavResult result = ack.result() != null ? ack.result().entry() : null;
        String desc = null;
        synchronized (pending) {
            for (Iterator<PendingCommand> it = pending.iterator(); it.hasNext(); ) {
                PendingCommand pc = it.next();
                if (pc.command == cmd) {
                    it.remove();
                    desc = pc.desc;
                    break;
                }
            }
        }
        String resultText = MavTexts.commandResult(result);
        log((desc != null
                ? "命令回执: " + desc
                : "命令回执: " + (cmd != null ? cmd.name() : "未知命令")) + " → " + resultText);
    }

    // ==================== 通道状态 ====================

    public void setSteer(int pwm) {
        steer = Pwm.clamp(pwm);
    }

    public void setThrottle(int pwm) {
        throttle = Pwm.clamp(pwm);
    }

    public void setPump(boolean on) {
        pump = on ? Pwm.ON : Pwm.OFF;
    }

    public void setBrush(boolean on) {
        brush = on ? Pwm.ON : Pwm.OFF;
    }

    public void setCh7(boolean on) {
        ch7 = on ? Pwm.ON : Pwm.OFF;
    }

    public void setCh8(boolean on) {
        ch8 = on ? Pwm.ON : Pwm.OFF;
    }

    public boolean isPumpOn() {
        return pump >= Pwm.ON;
    }

    public boolean isBrushOn() {
        return brush >= Pwm.ON;
    }

    public boolean isCh7On() {
        return ch7 >= Pwm.ON;
    }

    public boolean isCh8On() {
        return ch8 >= Pwm.ON;
    }

    public int getSteer() {
        return steer;
    }

    public int getThrottle() {
        return throttle;
    }

    public int getPump() {
        return pump;
    }

    public int getBrush() {
        return brush;
    }

    public int getCh7() {
        return ch7;
    }

    public int getCh8() {
        return ch8;
    }

    /** 安全默认：摇杆回中、辅助通道回关 */
    public void resetChannels() {
        resetChannelsInternal();
    }

    private void resetChannelsInternal() {
        steer = Pwm.CENTER;
        throttle = Pwm.CENTER;
        pump = Pwm.OFF;
        brush = Pwm.OFF;
        ch7 = Pwm.OFF;
        ch8 = Pwm.OFF;
    }

    /** 心跳是否新鲜（解锁等危险操作的准入判断） */
    public boolean isHeartbeatFresh(long timeoutMs) {
        long last = telemetry.lastHeartbeatMs;
        return isConnected() && last > 0 && System.currentTimeMillis() - last < timeoutMs;
    }

    // ==================== 工具 ====================

    private void post(Runnable r) {
        ui.post(r);
    }

    private void log(String message) {
        post(() -> listener.onLog(message));
    }

    private void closeQuietly(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** 把底层网络异常转成用户可读的中文提示 */
    private String friendlyError(String host, Exception e) {
        if (e instanceof SocketTimeoutException) {
            return "连接超时：请确认手机已连上 DroneBridge WiFi，且飞控已上电";
        }
        if (e instanceof ConnectException) {
            return "连接被拒绝(" + host + ")：端口未开放或设备不在线";
        }
        if (e instanceof UnknownHostException) {
            return "无法解析主机名：" + host;
        }
        if (e instanceof NoRouteToHostException) {
            return "网络不可达：请检查手机 WiFi 连接";
        }
        if (e instanceof IOException) {
            return "网络错误: " + e.getMessage();
        }
        return e.getClass().getSimpleName() + ": " + e.getMessage();
    }

    /** 待回执命令 */
    private static final class PendingCommand {
        final MavCmd command;
        final float[] params;
        final String desc;
        int sends = 0;
        long nextSendAtMs = 0;

        PendingCommand(MavCmd command, float[] params, String desc) {
            this.command = command;
            this.params = params;
            this.desc = desc;
        }
    }
}
