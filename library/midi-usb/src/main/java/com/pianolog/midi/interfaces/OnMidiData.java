package com.pianolog.midi.interfaces;

/**
 * 适配安卓各版本 midi 数据回调
 *
 * 因 {@link android.media.midi.MidiReceiver} 在sdk23加入
 *
 * @author liben
 * @date 11/30/20
 */
public interface OnMidiData {
    void onData(byte[] data, int offset, int count, long timestamp);
}
