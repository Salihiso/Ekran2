package com.ekran;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.Locale;

public class MainActivity extends Activity {
    private volatile boolean running = false;
    private Socket socket;
    private MediaCodec codec;
    private String currentIp;
    private boolean debugMode = false;
    private boolean inStream = false;

    private volatile long totalBytes = 0;
    private volatile int decodedFrames = 0;
    private volatile int droppedFrames = 0;
    private volatile int streamWidth = 0;
    private volatile int streamHeight = 0;
    private volatile String streamStatus = "Baglaniyor...";
    private long connectTimeMs = 0;

    private TextView debugView;
    private Handler uiHandler;
    private Runnable debugUpdater;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        uiHandler = new Handler(Looper.getMainLooper());
        showMenu();
    }

    private void showMenu() {
        stopStream();
        inStream = false;

        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        String savedIp = prefs.getString("ip", "192.168.42.99");
        boolean savedDebug = prefs.getBoolean("debug", false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#121212"));
        root.setPadding(80, 40, 80, 40);

        TextView title = new TextView(this);
        title.setText("Ekran 2 Baglantisi");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, 24);

        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#242424"));
        inputBg.setStroke(2, Color.parseColor("#4A90E2"));
        inputBg.setCornerRadius(10);

        final EditText ipInput = new EditText(this);
        ipInput.setText(savedIp);
        ipInput.setHint("PC IP Adresi (ornek: 192.168.42.99)");
        ipInput.setHintTextColor(Color.parseColor("#888888"));
        ipInput.setTextColor(Color.WHITE);
        ipInput.setTextSize(20);
        ipInput.setSingleLine(true);
        ipInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        ipInput.setBackground(inputBg);
        ipInput.setPadding(24, 18, 24, 18);

        final CheckBox debugCheck = new CheckBox(this);
        debugCheck.setText("Debug Modu (Ekranda canli yayin bilgilerini goster)");
        debugCheck.setTextColor(Color.parseColor("#DDDDDD"));
        debugCheck.setTextSize(15);
        debugCheck.setChecked(savedDebug);
        LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        checkParams.setMargins(0, 20, 0, 24);
        debugCheck.setLayoutParams(checkParams);

        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(Color.parseColor("#0066CC"));
        btnBg.setCornerRadius(10);

        Button btn = new Button(this);
        btn.setText("Baglan (Port 5000)");
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(18);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setBackground(btnBg);
        btn.setPadding(24, 18, 24, 18);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                currentIp = ipInput.getText().toString().trim();
                debugMode = debugCheck.isChecked();
                getPreferences(MODE_PRIVATE).edit()
                        .putString("ip", currentIp)
                        .putBoolean("debug", debugMode)
                        .apply();
                startViewer();
            }
        });

        root.addView(title);
        root.addView(ipInput);
        root.addView(debugCheck);
        root.addView(btn);
        setContentView(root);
    }

    private void startViewer() {
        inStream = true;
        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(Color.BLACK);

        SurfaceView sv = new SurfaceView(this);
        sv.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                startStream(holder.getSurface());
            }
            @Override
            public void surfaceChanged(SurfaceHolder holder, int f, int w, int h) {}
            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                stopStream();
            }
        });
        container.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (debugMode) {
            debugView = new TextView(this);
            debugView.setTextColor(Color.parseColor("#00FF66"));
            debugView.setBackgroundColor(Color.argb(180, 0, 0, 0));
            debugView.setTypeface(Typeface.MONOSPACE);
            debugView.setTextSize(12);
            debugView.setPadding(16, 12, 16, 12);
            debugView.setText("Debug baslatiliyor...");

            FrameLayout.LayoutParams overlayParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            overlayParams.gravity = Gravity.TOP | Gravity.LEFT;
            overlayParams.setMargins(16, 16, 16, 16);
            container.addView(debugView, overlayParams);
        } else {
            debugView = null;
        }

        setContentView(container);
        hideSystemUI();
    }

    private void hideSystemUI() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        );
    }

    private void startDebugLoop() {
        if (!debugMode || debugView == null) return;
        final long[] lastBytes = {0};
        final int[] lastFrames = {0};

        debugUpdater = new Runnable() {
            @Override
            public void run() {
                if (!running || debugView == null) return;
                long curBytes = totalBytes;
                int curFrames = decodedFrames;

                int fps = curFrames - lastFrames[0];
                long deltaBytes = curBytes - lastBytes[0];
                lastFrames[0] = curFrames;
                lastBytes[0] = curBytes;

                double mbps = (deltaBytes * 8.0) / 1000000.0;
                double totalMb = curBytes / (1024.0 * 1024.0);
                long sec = (SystemClock.elapsedRealtime() - connectTimeMs) / 1000L;
                String res = (streamWidth > 0) ? (streamWidth + "x" + streamHeight) : "Algilaniyor";

                String info = String.format(Locale.US,
                        "[DEBUG KONSOL]\n" +
                        "Durum  : %s\n" +
                        "Sunucu : %s:5000\n" +
                        "Cozun. : %s\n" +
                        "FPS    : %d fps\n" +
                        "Hiz    : %.2f Mbps (Toplam: %.1f MB)\n" +
                        "Kare   : %d (Atlanan: %d)\n" +
                        "Sure   : %02d:%02d\n" +
                        "[Kapatmak icin Geri tusuna basin]",
                        streamStatus, currentIp, res, fps, mbps, totalMb,
                        curFrames, droppedFrames, sec / 60, sec % 60);

                debugView.setText(info);
                uiHandler.postDelayed(this, 1000);
            }
        };
        uiHandler.post(debugUpdater);
    }

    private void startStream(final Surface surface) {
        stopStream();
        running = true;
        totalBytes = 0;
        decodedFrames = 0;
        droppedFrames = 0;
        streamWidth = 0;
        streamHeight = 0;
        streamStatus = "Baglaniyor...";
        connectTimeMs = SystemClock.elapsedRealtime();

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                startDebugLoop();
            }
        });

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    socket = new Socket();
                    socket.setTcpNoDelay(true);
                    socket.connect(new InetSocketAddress(currentIp, 5000), 5000);
                    streamStatus = "Aktif (H.264 HW)";
                    InputStream in = socket.getInputStream();

                    MediaFormat format = MediaFormat.createVideoFormat("video/avc", 1024, 768);
                    format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 524288);
                    codec = MediaCodec.createDecoderByType("video/avc");
                    codec.configure(format, surface, null, 0);
                    codec.start();

                    final MediaCodec activeCodec = codec;
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                            while (running) {
                                try {
                                    int outIdx = activeCodec.dequeueOutputBuffer(info, 10000);
                                    if (outIdx >= 0) {
                                        activeCodec.releaseOutputBuffer(outIdx, true);
                                        decodedFrames++;
                                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                        MediaFormat outFmt = activeCodec.getOutputFormat();
                                        streamWidth = outFmt.getInteger(MediaFormat.KEY_WIDTH);
                                        streamHeight = outFmt.getInteger(MediaFormat.KEY_HEIGHT);
                                    }
                                } catch (Exception e) {
                                    break;
                                }
                            }
                        }
                    }).start();

                    ByteBuffer[] inputBuffers = codec.getInputBuffers();
                    byte[] buf = new byte[512 * 1024];
                    int len = 0;

                    while (running) {
                        if (len >= buf.length - 65536) len = 0;
                        int read = in.read(buf, len, Math.min(32768, buf.length - len));
                        if (read <= 0) break;
                        len += read;
                        totalBytes += read;

                        int start = findStartCode(buf, 0, len);
                        if (start < 0) {
                            len = 0;
                            continue;
                        }

                        while (running) {
                            int scLen = (start + 2 < len && buf[start + 2] == 1) ? 3 : 4;
                            int next = findStartCode(buf, start + scLen, len);
                            if (next < 0) break;

                            int nalLen = next - start;
                            int nalType = (start + scLen < len) ? (buf[start + scLen] & 0x1F) : 0;
                            int flags = (nalType == 7 || nalType == 8) ? MediaCodec.BUFFER_FLAG_CODEC_CONFIG : 0;

                            int inIdx = codec.dequeueInputBuffer(10000);
                            if (inIdx >= 0) {
                                ByteBuffer inBuf = inputBuffers[inIdx];
                                if (nalLen <= inBuf.capacity()) {
                                    inBuf.clear();
                                    inBuf.put(buf, start, nalLen);
                                    codec.queueInputBuffer(inIdx, 0, nalLen, System.nanoTime() / 1000L, flags);
                                } else {
                                    droppedFrames++;
                                    codec.queueInputBuffer(inIdx, 0, 0, 0, 0);
                                }
                            } else {
                                droppedFrames++;
                            }
                            start = next;
                        }

                        if (start > 0) {
                            System.arraycopy(buf, start, buf, 0, len - start);
                            len -= start;
                        }
                    }
                } catch (final Exception e) {
                    streamStatus = "Hata: " + e.getMessage();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, "Hata: " + e.getMessage(), Toast.LENGTH_LONG).show();
                            showMenu();
                        }
                    });
                } finally {
                    stopStream();
                }
            }
        }).start();
    }

    private int findStartCode(byte[] data, int from, int len) {
        for (int i = from; i <= len - 3; i++) {
            if (data[i] == 0 && data[i + 1] == 0) {
                if (data[i + 2] == 1) return i;
                if (i <= len - 4 && data[i + 2] == 0 && data[i + 3] == 1) return i;
            }
        }
        return -1;
    }

    private synchronized void stopStream() {
        running = false;
        if (uiHandler != null && debugUpdater != null) {
            uiHandler.removeCallbacks(debugUpdater);
        }
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        socket = null;
        try {
            if (codec != null) {
                codec.stop();
                codec.release();
            }
        } catch (Exception ignored) {}
        codec = null;
    }

    @Override
    public void onBackPressed() {
        if (inStream) showMenu();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        stopStream();
        super.onDestroy();
    }
}
