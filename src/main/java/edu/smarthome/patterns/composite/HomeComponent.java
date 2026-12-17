package edu.smarthome.patterns.composite;

/** Component shared by individual devices and groups of devices. */
public interface HomeComponent {
  String name();
  void turnOn();
}
