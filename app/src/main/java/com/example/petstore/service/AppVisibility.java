package com.example.petstore.service;

public final class AppVisibility {

    private int startedActivities;
    private boolean changingConfiguration;

    public synchronized void started() {
        startedActivities++;
        changingConfiguration = false;
    }

    public synchronized void stopped(boolean changingConfiguration) {
        if (startedActivities > 0) {
            startedActivities--;
        }
        if (startedActivities == 0) {
            this.changingConfiguration = changingConfiguration;
        }
    }

    public synchronized boolean isForeground() {
        return startedActivities > 0 || changingConfiguration;
    }
}
