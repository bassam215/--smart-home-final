package edu.smarthome.patterns.strategy;

public final class AwayPolicy implements EnergyPolicy {
  @Override
  public String name() {
    return "AWAY";
  }

  @Override
  public void apply(EnergyContext context) {
    context.turnOffTypes("LIGHT", "PLUG");
  }
}