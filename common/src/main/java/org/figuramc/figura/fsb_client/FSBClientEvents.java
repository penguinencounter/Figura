package org.figuramc.figura.fsb_client;

import net.minecraft.client.Minecraft;
import org.figuramc.fsb2.api.config.ServerIdentification;
import org.figuramc.fsb2.api.utils.AsyncEventSystem;
import org.figuramc.fsb2.api.utils.AsyncEventSystem.AsyncEventBus;
import org.figuramc.fsb2.api.utils.AsyncEventSystem.AsyncReturnableEventBus;
import org.figuramc.fsb2.api.utils.ImmediateEventSystem;
import org.figuramc.fsb2.api.utils.ImmediateEventSystem.Event;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public class FSBClientEvents {
    public static final FSBClientEvents INSTANCE = new FSBClientEvents();

    private FSBClientEvents() {
    }

    public static void enqueue(Runnable action) {
        Minecraft.getInstance().execute(action);
    }

    public static CompletableFuture<Void> enqueueAndWait(Runnable action) {
        CompletableFuture<Void> fut = new CompletableFuture<>();
        enqueue(() -> {
            action.run();
            fut.complete(null);
        });
        return fut;
    }

    public static <T> CompletableFuture<T> enqueueAndWait(Supplier<T> action) {
        CompletableFuture<T> fut = new CompletableFuture<>();
        enqueue(() -> fut.complete(action.get()));
        return fut;
    }

    public static <T extends Event, C, R> AsyncEventSystem.AsyncFSBReturnableEventHandler<T, C, R> onMainThread(
            ImmediateEventSystem.FSBReturnableEventHandler<T, C, R> syncHandler
    ) {
        return (event, context, previous) -> enqueueAndWait(() -> syncHandler.act(event, context, previous));
    }

    public static <T extends Event, C> AsyncEventSystem.AsyncFSBEventHandler<T, C> onMainThread(
            ImmediateEventSystem.FSBEventHandler<T, C> syncHandler
    ) {
        return (event, context) -> enqueueAndWait(() -> syncHandler.act(event, context));
    }

    public static class ServerID extends Event {
        public final ServerIdentification ident;
        public final String ip;
        public final String displayName;

        public ServerID(ServerIdentification ident, String ip, String displayName) {
            this.ident = ident;
            this.ip = ip;
            this.displayName = displayName;
        }
    }

    public static class UploadProgress extends Event {
        public final int completed;
        public final int total;

        public UploadProgress(int completed, int total) {
            this.completed = completed;
            this.total = total;
        }
    }

    public static class UploadStateChange extends Event {
        public final String message;

        public UploadStateChange(String message) {
            this.message = message;
        }
    }

    public AsyncReturnableEventBus<ServerID, ClientSession, ConnectionPolicyManager.ConnectionPolicy> serverConnected = new AsyncReturnableEventBus<>();
    public AsyncEventBus<ServerID, ClientSession> serverReconfigured = new AsyncEventBus<>();
    public AsyncEventBus<UploadProgress, ClientSession> uploadProgressed = new AsyncEventBus<>();
    public AsyncEventBus<UploadStateChange, ClientSession> uploadFailed = new AsyncEventBus<>();
    public AsyncEventBus<UploadStateChange, ClientSession> uploaded = new AsyncEventBus<>();
}
