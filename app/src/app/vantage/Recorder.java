package app.vantage;

import android.content.Context;
import android.media.MediaRecorder;

/** One recording: the filtered camera picture, and sound if allowed. */
final class Recorder {
    private final Gl gl;
    private final VideoFile file;
    private final MediaRecorder recorder;

    /** turn: 0/90/180/270, how the phone is held. */
    Recorder(Context c, Gl gl, int turn, boolean sound, MediaRecorder.OnErrorListener problem) throws Exception {
        this.gl = gl;
        file = new VideoFile(c, "");
        MediaRecorder r = null;
        try {
            int w = 1440, h = 1920; // upright, the same framing as the screen
            try {
                r = prepare(turn, sound, w, h);
            } catch (Exception tooBig) {
                w = 1080;
                h = 1440;
                r = prepare(turn, sound, w, h);
            }
            r.setOnErrorListener(problem);
            gl.record(r.getSurface(), w, h, turn);
            r.start();
        } catch (Exception e) {
            try { gl.stopRecording(); } catch (RuntimeException ignored) { } // the file must still be closed
            if (r != null) r.release();
            file.discard();
            throw e;
        }
        recorder = r;
    }

    private MediaRecorder prepare(int turn, boolean sound, int w, int h) throws Exception {
        MediaRecorder r = new MediaRecorder(); // the newer constructor needs Android 12
        try {
            if (sound) r.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setOutputFile(file.out.getFileDescriptor());
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            r.setVideoSize(w, h);
            r.setVideoFrameRate(30);
            r.setVideoEncodingBitRate(w * h * 7);
            if (sound) {
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                r.setAudioSamplingRate(48000);
                r.setAudioEncodingBitRate(128000);
            }
            r.setOrientationHint(turn);
            r.prepare();
            return r;
        } catch (Exception e) {
            r.release();
            throw e;
        }
    }

    /** Throws if nothing usable was recorded. */
    void stop() throws Exception {
        try { gl.stopRecording(); } catch (RuntimeException ignored) { } // the file must still be closed
        try {
            recorder.stop();
            file.keep();
        } catch (Exception e) {
            file.discard();
            throw e;
        } finally {
            recorder.release();
        }
    }
}
