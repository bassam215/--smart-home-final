package edu.smarthome.patterns.adapter;

import edu.smarthome.patterns.common.SimulatedDevice;

/** Translates the common interface to Vendor B's SDK. */
public final class VendorBAdapter implements SimulatedDevice {
  private final String name;
  private final String type;
  private final VendorBDevice device;
  public VendorBAdapter(String name, String type) {
    this.name = name;
    this.type = type;
    this.device = new VendorBDevice();
  }
  public String name() { return name; }
  public String type() { return type; }
  public String vendor() { return "Vendor B"; }
  public void turnOn() { device.switchOn(); }
  public void turnOff() { device.switchOff(); }
  public boolean isOn() { return device.active(); }
  public void setBrightness(int value) { device.adjustLevel(value); }
  public int brightness() { return device.level(); }
  public void setTemperature(double value) { device.configureTemperature(value * 9.0 / 5 + 32); }
  public double temperature() { return (device.fahrenheit() - 32) * 5.0 / 9; }
}