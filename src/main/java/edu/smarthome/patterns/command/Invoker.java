package edu.smarthome.patterns.command;

/**
 * Invoker receives a command and asks it to execute.
 */
public class Invoker {

    public void run(Action action) {
        action.execute();
    }
}
