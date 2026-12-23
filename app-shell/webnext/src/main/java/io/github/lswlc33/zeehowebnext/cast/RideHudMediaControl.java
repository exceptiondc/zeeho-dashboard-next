package io.github.lswlc33.zeehowebnext.cast;

import android.content.Context;
import android.media.AudioManager;
import android.view.KeyEvent;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * 骑行投屏期间，把仪表把件按键转成手机系统媒体键。
 *
 * <p>只处理已核对过的极核按键码：上、下、SET。返回键和主页键不映射，避免骑行中误触。
 */
final class RideHudMediaControl {

    /** 控制通道按键帧。 */
    static final int MSG_KEY = 0x00010350;
    /** 上键。 */
    static final int KEY_UP = 0x1050;
    /** 下键。 */
    static final int KEY_DOWN = 0x1051;
    /** SET 确认键。 */
    static final int KEY_SET = 0x1070;
    /** 按下。 */
    static final int TYPE_PRESS = 0;
    /** 抬起。 */
    static final int TYPE_RELEASE = 1;
    /** 单击。 */
    static final int TYPE_CLICK = 2;
    /** 同一按键重复上报的最短间隔。 */
    static final long DEBOUNCE_MS = 280L;

    /** 一次可执行的媒体动作；无法映射时返回 {@code null}。 */
    enum Action {
        PREVIOUS(KeyEvent.KEYCODE_MEDIA_PREVIOUS),
        NEXT(KeyEvent.KEYCODE_MEDIA_NEXT),
        PLAY_PAUSE(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);

        final int keyCode;

        Action(int keyCode) {
            this.keyCode = keyCode;
        }
    }

    /** 解析后的仪表按键。 */
    static final class Event {
        final int code;
        final int type;

        Event(int code, int type) {
            this.code = code;
            this.type = type;
        }
    }

    private int lastCode = -1;
    private long lastAt;

    /** 从 0x10350 的 JSON 载荷解析按键；非法载荷返回 {@code null}。 */
    static Event parse(byte[] body) {
        if (body == null || body.length == 0) return null;
        String text = new String(body, StandardCharsets.UTF_8).trim();
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == 0) end--;
        if (end == 0) return null;
        try {
            JSONObject json = new JSONObject(text.substring(0, end));
            int code = json.optInt("code", -1);
            int type = json.optInt("type", -1);
            if (code < 0 || type < 0) return null;
            return new Event(code, type);
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * 把一次按键收成媒体动作。
     *
     * <p>单击优先；部分固件只报按下/抬起，因此抬起也会触发。同一键在间隔内只执行一次。
     */
    synchronized Action accept(int code, int type, long now) {
        Action action = map(code);
        if (action == null) return null;
        if (type != TYPE_CLICK && type != TYPE_RELEASE) return null;
        if (code == lastCode && now - lastAt < DEBOUNCE_MS) return null;
        lastCode = code;
        lastAt = now;
        return action;
    }

    /** 上键上一曲，下键下一曲，SET 播放或暂停。 */
    static Action map(int code) {
        if (code == KEY_UP) return Action.PREVIOUS;
        if (code == KEY_DOWN) return Action.NEXT;
        if (code == KEY_SET) return Action.PLAY_PAUSE;
        return null;
    }

    /** 向系统派发一对媒体键按下/抬起，交给当前手机音乐播放器。 */
    static boolean dispatch(Context context, Action action) {
        if (context == null || action == null) return false;
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio == null) return false;
        long now = android.os.SystemClock.uptimeMillis();
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, action.keyCode, 0));
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, action.keyCode, 0));
        return true;
    }

    synchronized void reset() {
        lastCode = -1;
        lastAt = 0L;
    }
}
