package com.aios.apptoolsdk.aidl;

parcelable Attachment {
    String name;
    String mimeType;
    ParcelFileDescriptor fd;

    static Attachment fromFd(String name, String mimeType, ParcelFileDescriptor fd);
}
