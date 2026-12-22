package org.woolinc.c2w.eventing;

import org.bukkit.Server;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.PluginManager;
import org.jspecify.annotations.NonNull;
import org.woolinc.c2w.C2W;
import org.woolinc.c2w.eventing.events.IC2WEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public class EventBus implements Listener {

    private final Map<Class<? extends Event>, List<MinecraftEventRegistration<? extends Event>>> minecraftEventListeners = new HashMap<>();
    //private final Map<Class<? extends IC2WEvent>, List<C2WEventRegistration<? extends Event>>> c2wEventListeners = new HashMap<>();

    private final C2W plugin;
    private final PluginManager pluginManager;

    public EventBus(C2W plugin, Server server){
        this.plugin = plugin;
        pluginManager = server.getPluginManager();
    }

    public <T extends Event>
    void registerMinecraftEventListener(Class<T> eventType, Consumer<T> listener) {
        var registration = new MinecraftEventRegistration<T>(this, eventType, listener);

        minecraftEventListeners
                .computeIfAbsent(eventType, k ->
                {
                    pluginManager.registerEvent(
                            eventType,
                            this,
                            EventPriority.NORMAL,
                            this::executor,
                            plugin
                    );

                    return new ArrayList<>();
                })
                .add(registration);
    }

    private <T extends Event>
    void unregisterMinecraftEventListener(Class<T> eventType, MinecraftEventRegistration<T> registration) {
        if (!minecraftEventListeners.containsKey(eventType)){
            return;
        }

        var listeners = minecraftEventListeners.get(eventType);

        var removed = listeners.remove(registration);

        try {
            if (removed && listeners.isEmpty()){
                Method method = eventType.getMethod("getHandlerList");
                HandlerList handlerList = (HandlerList) method.invoke(null);
                handlerList.unregister(this);

                minecraftEventListeners.remove(eventType);
            }
        }
        catch (Exception _) {}
    }

    private void executor(@NonNull Listener listener, @NonNull Event event){
        pushMinecraftEvent(event);
    }

    @SuppressWarnings("unchecked")
    public <T extends Event>
    void pushMinecraftEvent(T event) {
        List<MinecraftEventRegistration<? extends Event>> eventListeners =
                minecraftEventListeners.get(event.getClass());

        if (eventListeners == null) {
            return;
        }

        for (MinecraftEventRegistration<? extends Event> listener : eventListeners) {
            MinecraftEventRegistration<T> typedRegistration = (MinecraftEventRegistration<T>) listener;
            try {
                typedRegistration.handle(event);
            }
            catch (Exception _) {}

        }
    }

/*    public <T extends IC2WEvent>
    void registerC2WEvent(Class<T> eventType, Consumer<T> listener) {
        c2wEventListeners
                .computeIfAbsent(eventType, k -> new ArrayList<>())
                .add(listener);listener
    }

    @SuppressWarnings("unchecked")
    public <T extends IC2WEvent>
    void pushInternalEvent(T event) {
        List<Consumer<? extends IC2WEvent>> eventListeners =
                c2wEventListeners.get(event.getClass());

        if (eventListeners == null) {
            return;
        }

        for (Consumer<? extends IC2WEvent> listener : eventListeners) {
            Consumer<T> typedListener = (Consumer<T>) listener;
            try {
                typedListener.accept(event);
            }
            catch (Exception _) {}
        }
    }*/

    private record MinecraftEventRegistration
                <T extends Event>(EventBus eventBus, Class<T> eventType, Consumer<T> handler) implements AutoCloseable {

        public void handle(T event) {
                try {
                    handler.accept(event);
                } catch (Exception _) {
                }
            }

            @Override
            public void close() {
                eventBus.unregisterMinecraftEventListener(eventType, this);
            }
        }

    /*private class C2WEventRegistration
            <T extends IC2WEvent> implements AutoCloseable{



        @Override
        public void close() throws Exception {

        }
    }*/
}
