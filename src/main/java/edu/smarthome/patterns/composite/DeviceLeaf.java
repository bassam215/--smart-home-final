package edu.smarthome.patterns.composite;

import edu.smarthome.patterns.common.SimulatedDevice;

/**
 * Leaf means one individual device in the group.
 */
public class DeviceLeaf implements HomeComponent {

    private String name;
    private SimulatedDevice device;

    public DeviceLeaf(String name, SimulatedDevice device) {
        this.name = name;
        this.device = device;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void turnOn() {
        device.turnOn();
    }
}
