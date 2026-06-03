package net.sf.robocode.ui.battleview;

import io.grpc.ConnectivityState;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import net.sf.robocode.battle.events.BattleEventDispatcher;
import net.sf.robocode.io.Logger;
import net.sf.robocode.ui.renderframe.proto.RenderFrame;
import net.sf.robocode.ui.renderframe.proto.RenderPipelineGrpc;
import robocode.control.events.BattleAdaptor;
import robocode.control.events.BattleFinishedEvent;
import robocode.control.events.BattleStartedEvent;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * gRPC client that sends render frame data to an external rendering pipeline.
 *
 * The client connects lazily on the first frame and uses a background thread
 * to avoid stalling the AWT rendering thread. If the external pipeline is not
 * reachable, frames are silently dropped.
 *
 * Configuration via system properties:
 *   render.pipeline.enabled - set to false to disable forwarding (default: true)
 *   render.pipeline.host  - gRPC server host (default: localhost)
 *   render.pipeline.port  - gRPC server port (default: 50051)
 *   render.pipeline.deadline.ms - RPC deadline in milliseconds (default: 10)
 *   render.pipeline.queue.max - maximum pending frames before dropping old frames (default: 3)
 */
public class RenderFrameGrpcClient {

    private static final String DEFAULT_HOST = "localhost";
    private static final int DEFAULT_PORT = 50051;
    private static final int DEFAULT_DEADLINE_MILLIS = 10;
    private static final int DEFAULT_MAX_QUEUE_SIZE = 3;
    private static final long WORKER_POLL_MILLIS = 250;

    private final boolean configuredEnabled;
    private final String host;
    private final int port;
    private final int deadlineMillis;
    private final int maxQueueSize;
    private final BlockingQueue<RenderFrame> frameQueue = new LinkedBlockingQueue<RenderFrame>();

    private ManagedChannel channel;
    private RenderPipelineGrpc.RenderPipelineBlockingStub blockingStub;
    private final AtomicBoolean channelReady = new AtomicBoolean(false);
    private final AtomicBoolean enabled;
    private final AtomicBoolean workerRunning = new AtomicBoolean(false);
    private Thread workerThread;

    public RenderFrameGrpcClient() {
        this.configuredEnabled = Boolean.parseBoolean(System.getProperty("render.pipeline.enabled", "true"));
        this.host = System.getProperty("render.pipeline.host", DEFAULT_HOST);
        this.port = Integer.getInteger("render.pipeline.port", DEFAULT_PORT);
        this.deadlineMillis = Integer.getInteger("render.pipeline.deadline.ms", DEFAULT_DEADLINE_MILLIS);
        this.maxQueueSize = Math.max(1, Integer.getInteger("render.pipeline.queue.max", DEFAULT_MAX_QUEUE_SIZE));
        this.enabled = new AtomicBoolean(false);
    }

    /**
     * Registers this client to listen for battle lifecycle events,
     * so the channel can be reset between battles.
     */
    public void attachToDispatcher(BattleEventDispatcher dispatcher) {
        dispatcher.addListener(new BattleAdaptor() {
            @Override
            public void onBattleStarted(BattleStartedEvent event) {
                setEnabled(true);
            }

            @Override
            public void onBattleFinished(BattleFinishedEvent event) {
                setEnabled(false);
            }
        });
    }

    /**
     * Enqueues a render frame for the background sender thread.
     * Does not perform gRPC work on the calling thread.
     */
    public void sendFrameAsync(RenderFrame frame) {
        if (!enabled.get()) {
            return;
        }

        ensureWorkerStarted();

        if (frameQueue.size() >= maxQueueSize) {
            frameQueue.clear();
        }
        frameQueue.offer(frame);
    }

    private void ensureWorkerStarted() {
        if (workerRunning.get()) {
            return;
        }

        synchronized (this) {
            if (workerRunning.get()) {
                return;
            }

            workerRunning.set(true);
            workerThread = new Thread(new Runnable() {
                public void run() {
                    runSender();
                }
            }, "Robocode render-frame gRPC sender");
            workerThread.setDaemon(true);
            workerThread.start();
        }
    }

    private void runSender() {
        while (workerRunning.get()) {
            try {
                RenderFrame frame = frameQueue.poll(WORKER_POLL_MILLIS, TimeUnit.MILLISECONDS);
                if (frame != null) {
                    sendFrameOnWorker(frame);
                }
            } catch (InterruptedException e) {
                if (!workerRunning.get()) {
                    break;
                }
            } catch (Exception e) {
                // Rendering must not be affected by exporter failures.
            }
        }
    }

    private void sendFrameOnWorker(RenderFrame frame) {
        try {
            RenderPipelineGrpc.RenderPipelineBlockingStub stub = getReadyStub();
            if (stub == null) {
                return;
            }
            stub.sendFrame(frame);
        } catch (StatusRuntimeException e) {
            Status.Code code = e.getStatus().getCode();
            if (code == Status.Code.UNAVAILABLE
                    || code == Status.Code.DEADLINE_EXCEEDED
                    || code == Status.Code.CANCELLED) {
                return;
            }
            Logger.logError("Render pipeline gRPC error: " + e.getMessage());
        } catch (Exception e) {
            // Channel creation or stub call failed - ignore and continue rendering.
        }
    }

    private RenderPipelineGrpc.RenderPipelineBlockingStub getReadyStub() {
        RenderPipelineGrpc.RenderPipelineBlockingStub stub = getStub();
        if (stub == null || channel == null) {
            return null;
        }

        ConnectivityState state = channel.getState(true);
        if (state != ConnectivityState.READY) {
            return null;
        }

        return stub.withDeadlineAfter(deadlineMillis, TimeUnit.MILLISECONDS);
    }

    private RenderPipelineGrpc.RenderPipelineBlockingStub getStub() {
        if (blockingStub != null && channelReady.get()) {
            return blockingStub;
        }

        synchronized (this) {
            if (blockingStub != null && channelReady.get()) {
                return blockingStub;
            }
            try {
                channel = ManagedChannelBuilder.forTarget(host + ":" + port)
                        .usePlaintext()
                        .build();
                blockingStub = RenderPipelineGrpc.newBlockingStub(channel);
                channelReady.set(true);
                return blockingStub;
            } catch (Exception e) {
                Logger.logError("Failed to create gRPC channel: " + e.getMessage());
                return null;
            }
        }
    }

    public void shutdown() {
        stopWorker();
        frameQueue.clear();
        channelReady.set(false);
        if (channel != null) {
            try {
                channel.shutdownNow().awaitTermination(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            channel = null;
            blockingStub = null;
        }
    }

    private void stopWorker() {
        workerRunning.set(false);
        Thread thread = workerThread;
        if (thread != null) {
            thread.interrupt();
            workerThread = null;
        }
    }

    public boolean isEnabled() {
        return enabled.get();
    }

    public void setEnabled(boolean enabled) {
        boolean shouldEnable = configuredEnabled && enabled;
        this.enabled.set(shouldEnable);
        if (!shouldEnable) {
            shutdown();
        }
    }
}
