package com.cancan.emibettersynthesischain.client;

/** 每步独立确认。取物前等预期结果出现，取物后只认本步库存增量。 */
final class OutputProgress {
    enum Action { WAIT, TAKE, CONFIRMED, TIMEOUT }

    private static final int MAX_POLLS = 10;
    private boolean requested;
    private long before;
    private long gain;
    private int polls;

    Action observe(boolean expectedInSlot, long owned) {
        if (!requested && expectedInSlot) {
            requested = true;
            before = owned;
            polls = 0;
            return Action.TAKE;
        }
        if (requested && owned > before) {
            gain = owned - before;
            return Action.CONFIRMED;
        }
        return ++polls >= MAX_POLLS ? Action.TIMEOUT : Action.WAIT;
    }

    int fallbackStage() {
        if (!requested) {
            return 0;
        }
        return switch (polls) {
            case 3 -> 1;
            case 6 -> 2;
            default -> 0;
        };
    }

    long gain() {
        return gain;
    }
}
