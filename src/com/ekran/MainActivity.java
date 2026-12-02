package com.ekran;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;

public class MainActivity extends Activity {
    private volatile boolean running = false;
    private Socket socket;
    private MediaCodec codec;
    private String currentIp;
    private boolean inStream = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showMenu();
    }

    private void showMenu() {
        stopStream();
        inStream = false;

        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        String savedIp = prefs.getString("ip", "192.168.42.99");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(Color.parseColor("#121212"));
        layout.setPadding(60, 40, 60, 40);

        final EditText ipInput = new EditText(this);
        ipInput.setText(savedIp);
        ipInput.setHint("PC IP Adresi (ornek: 192.168.42.99)");
        ipInput.setTextColor(Color.WHITE);
        ipInput.setTextSize(20);
        ipInput.setSingleLine(true);

        Button btn = new Button(this);
        btn.setText("Baglan (Port 5000)");
        btn.setTextSize(18);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                currentIp = ipInput.getText().toString().trim();
                getPreferences(MODE_PRIVATE).edit().putString("ip", currentIp).apply();
                startViewer();
            }
        });

        layout.addView(ipInput);
        layout.addView(btn);
        setContentView(layout);
    }

    private void startViewer() {
        inStream = true;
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
        setContentView(sv);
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

    private void startStream(final Surface surface) {
        stopStream();
        running = true;

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    socket = new Socket();
                    socket.setTcpNoDelay(true);
                    socket.connect(new InetSocketAddress(currentIp, 5000), 5000);
                    InputStream in = socket.getInputStream();

                    MediaFormat format = MediaFormat.createVideoFormat("video/avc", 1024, 576);
                    format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 262144);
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
                                    codec.queueInputBuffer(inIdx, 0, 0, 0, 0);
                                }
                            }
                            start = next;
                        }

                        if (start > 0) {
                            System.arraycopy(buf, start, buf, 0, len - start);
                            len -= start;
                        }
                    }
                } catch (final Exception e) {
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
