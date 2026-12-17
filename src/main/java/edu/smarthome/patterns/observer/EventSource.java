package edu.smarthome.patterns.observer;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps a list of listeners and informs them when an event happens.
 */
public class EventSource {

    private List<Listener> listeners = new ArrayList<Listener>();

    public void subscribe(Listener listener) {
        listeners.add(listener);
    }

    public void unsubscribe(Listener listener) {
        listeners.remove(listener);
    }

    public void publish(String event) {
        // Tell every registered listener about the event.
        for (Listener listener : listeners) {
            listener.onEvent(event);
        }
    }
}
