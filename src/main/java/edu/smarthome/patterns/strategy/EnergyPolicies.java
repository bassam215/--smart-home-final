package edu.smarthome.patterns.strategy;

/**
 * Chooses the energy policy requested by the user.
 */
public class EnergyPolicies {

    private EnergyPolicies() {
    }

    public static EnergyPolicy choose(String name) {
        if (name == null) {
            return new ComfortPolicy();
        }

        if (name.trim().equalsIgnoreCase("ECO")) {
            return new EcoPolicy();
        }

        if (name.trim().equalsIgnoreCase("AWAY")) {
            return new AwayPolicy();
        }

        return new ComfortPolicy();
    }
}
