package com.tomato.order;

public enum TransitionEffect {
    NONE,
    CREATE_DISPATCH_JOB,
    RELEASE_RIDER_CAPACITY,
    EXPIRE_OFFERS_AND_RELEASE_CAPACITY
}
