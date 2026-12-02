package com.example.petstore.service;

import static org.junit.Assert.*;

import org.junit.Test;

public class AppVisibilityTest {

    @Test
    public void aBackgroundServiceDoesNotMakeTheAppVisible() {
        assertFalse(new AppVisibility().isForeground());
    }

    @Test
    public void navigationBetweenScreensKeepsTheAppVisible() {
        AppVisibility state = new AppVisibility();
        state.started();
        state.started();
        state.stopped(false);
        assertTrue(state.isForeground());
        state.stopped(false);
        assertFalse(state.isForeground());
    }

    @Test
    public void rotationDoesNotAllowAPopupBetweenActivities() {
        AppVisibility state = new AppVisibility();
        state.started();
        state.stopped(true);
        assertTrue(state.isForeground());
        state.started();
        state.stopped(false);
        assertFalse(state.isForeground());
    }
}
