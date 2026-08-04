package com.aios.apptoolsdk.aidl;

import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;

public class Attachment implements Parcelable {
    public final String name;
    public final String mimeType;
    public final ParcelFileDescriptor fd;

    public Attachment(String name, String mimeType, ParcelFileDescriptor fd) {
        this.name = name;
        this.mimeType = mimeType;
        this.fd = fd;
    }

    protected Attachment(Parcel in) {
        name = in.readString();
        mimeType = in.readString();
        fd = in.readParcelable(ParcelFileDescriptor.class.getClassLoader());
    }

    public static final Creator<Attachment> CREATOR = new Creator<>() {
        @Override public Attachment createFromParcel(Parcel in) { return new Attachment(in); }
        @Override public Attachment[] newArray(int size) { return new Attachment[size]; }
    };

    @Override public int describeContents() { return fd != null ? Parcelable.CONTENTS_FILE_DESCRIPTOR : 0; }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(name);
        dest.writeString(mimeType);
        dest.writeParcelable(fd, flags);
    }

    public static Attachment fromFd(String name, String mimeType, ParcelFileDescriptor fd) {
        return new Attachment(name, mimeType, fd);
    }
}
