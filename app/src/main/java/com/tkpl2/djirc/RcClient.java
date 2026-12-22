package com.tkpl2.djirc;

import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * Streams RC state from the DJI service on 127.0.0.1:40007.
 *
 * <p>Runs one daemon thread that connects, sends the keepalive every 40 ms,
 * decodes frames and reconnects once a second after any failure. The port
 * takes only one such client besides DJI's own, so only one app (a game or
 * the tester) can read the controls at a time.
 *
 * <p>Listener calls come from the client thread.
 */
public final class RcClient {
    private static final String TAG = "DjiRcClient";
    private static final long KEEPALIVE_MS = 40;
    private static final long RECONNECT_MS = 1000;

    public interface Listener {
        /** A new RC state report, about 10 per second. */
        void onState(RcState state);

        /** Connected, or disconnected with the reason. */
        default void onConnection(boolean connected, String detail) {}
    }

    private final Listener mListener;
    private volatile boolean mRunning;
    private volatile Socket mSocket;
    private Thread mThread;

    private volatile boolean mConnected;
    private volatile long mStateFrames, mOtherFrames;

    public RcClient(Listener listener) {
        mListener = listener;
    }

    public synchronized void start() {
        if (mThread != null) return;
        mRunning = true;
        mThread = new Thread(this::run, "DjiRcClient");
        mThread.setDaemon(true);
        mThread.start();
    }

    /** Stops and joins the client thread, releasing the port for other apps. */
    public synchronized void stop() {
        Thread thread = mThread;
        if (thread == null) return;
        mRunning = false;
        Socket socket = mSocket;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
        thread.interrupt();
        try {
            thread.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        mThread = null;
    }

    public boolean connected() {
        return mConnected;
    }

    /** RC state packets received since start. */
    public long stateFrames() {
        return mStateFrames;
    }

    /** Other DUML packets received since start. */
    public long otherFrames() {
        return mOtherFrames;
    }

    private void run() {
        while (mRunning) {
            try (Socket s = new Socket()) {
                mSocket = s;
                s.setTcpNoDelay(true);
                s.connect(new InetSocketAddress(Duml.HOST, Duml.PORT), 1000);
                s.setSoTimeout(20);
                Log.i(TAG, "connected to " + Duml.HOST + ":" + Duml.PORT);
                mConnected = true;
                mListener.onConnection(true, "connected");
                pump(s.getInputStream(), s.getOutputStream());
            } catch (IOException e) {
                if (mRunning) Log.w(TAG, "connection: " + e.getMessage());
                if (mConnected) {
                    mConnected = false;
                    mListener.onConnection(false, String.valueOf(e.getMessage()));
                } else if (mRunning) {
                    mListener.onConnection(false, String.valueOf(e.getMessage()));
                }
            } finally {
                mSocket = null;
            }
            if (!mRunning) break;
            try {
                Thread.sleep(RECONNECT_MS);
            } catch (InterruptedException e) {
                break;
            }
        }
        if (mConnected) {
            mConnected = false;
            mListener.onConnection(false, "stopped");
        }
    }

    private void pump(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        int len = 0, seq = 0;
        long nextKeepalive = 0;
        Duml.PacketSink sink = (b, p, length) -> {
            if (Duml.isRcState(b, p, length)) {
                mStateFrames++;
                mListener.onState(new RcState(b, p + Duml.PACKET_HEADER, System.currentTimeMillis()));
            } else {
                mOtherFrames++;
            }
        };
        while (mRunning) {
            long now = System.currentTimeMillis();
            if (now >= nextKeepalive) {
                out.write(Duml.keepalive(seq));
                seq = (seq + 1) & 0xFFFF;
                nextKeepalive = now + KEEPALIVE_MS;
            }
            int n;
            try {
                n = in.read(buf, len, buf.length - len);
            } catch (SocketTimeoutException e) {
                continue;
            }
            if (n < 0) throw new IOException("closed by RC (port busy? another app may hold it)");
            len = Duml.consumeFrames(buf, len + n, sink);
        }
    }
}
