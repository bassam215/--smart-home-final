package edu.smarthome.patterns.chain;

/**
 * Simple object that carries an alert message and its severity.
 */
public class Alert {

    private String message;
    private String severity;

    public Alert(String message, String severity) {
        this.message = message;
        this.severity = severity;
    }

    public String getMessage() {
        return message;
    }

    public String getSeverity() {
        return severity;
    }
}
