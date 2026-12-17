package edu.smarthome.patterns.adapter;

import edu.smarthome.patterns.common.SimulatedDevice;

/** Adapter translates the application's ON/OFF interface to a vendor power API. */
public final class DeviceAdapter implements SimulatedDevice {

  private final String name;
  private final String type;
  private final String vendor;
  private final VendorPowerDevice adaptee;

  public DeviceAdapter(String name, String type, String vendor) {
    this(name, type, vendor, new VendorPowerDevice());
  }

  public DeviceAdapter(
    String name,
    String type,
    String vendor,
    VendorPowerDevice adaptee
  ) {
    this.name = name;
    this.type = type;
    this.vendor = vendor;
    this.adaptee = adaptee;
  }

  @Override
  public String name() {
    return name;
  }

  @Override
  public String type() {
    return type;
  }

  @Override
  public String vendor() {
    return vendor;
  }

  @Override
  public void turnOn() {
    adaptee.setPower(true);
  }

  @Override
  public void turnOff() {
    adaptee.setPower(false);
  }

  @Override
  public boolean isOn() {
    return adaptee.isPowerOn();
  }
  public void setBrightness(int value) { adaptee.setBrightness(value); }
  public int brightness() { return adaptee.brightness(); }
  public void setTemperature(double value) { adaptee.setTemperature(value); }
  public double temperature() { return adaptee.temperature(); }
}
