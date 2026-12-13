package com.zing.zalo.control;

public final class ContactProfile {
    public String c = "";
    public String d = "";

    public ContactProfile() {
    }

    public ContactProfile(String uid, String displayName) {
        this.c = uid;
        this.d = displayName;
    }

    @Override
    public String toString() {
        return "ContactProfile{uid='" + c + "', dpn='" + d + "'}";
    }
}
