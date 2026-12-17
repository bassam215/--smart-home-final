package edu.smarthome.patterns.composite;

import java.util.ArrayList;
import java.util.List;

/**
 * Composite means a group that can contain devices or other groups.
 */
public class RoomGroup implements HomeComponent {

    private String name;
    private List<HomeComponent> components = new ArrayList<HomeComponent>();

    public RoomGroup(String name) {
        this.name = name;
    }

    public void add(HomeComponent component) {
        components.add(component);
    }

    public void remove(HomeComponent component) {
        components.remove(component);
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void turnOn() {
        // Turn on each device or child group.
        for (HomeComponent component : components) {
            component.turnOn();
        }
    }
}
