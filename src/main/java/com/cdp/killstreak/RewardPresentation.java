package com.cdp.killstreak;

enum RewardPresentation {
    QUADCOPTER(29, true), RADIO(21, false), TABLET(29, true), GUIDE(240, false), GUNSHIP(26, true);

    final int ticks;
    final boolean locksMovement;

    RewardPresentation(int ticks, boolean locksMovement) {
        this.ticks = ticks;
        this.locksMovement = locksMovement;
    }
}
