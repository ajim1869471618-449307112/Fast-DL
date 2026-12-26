package com.azim.fast.dl.model;

import java.io.Serializable;

public class UpdateDescriptor implements Serializable {
    public boolean updateAvailable;
    public boolean forceUpdate = true;
    public int latestVersionCode;
    public String latestVersionName;
    public String apkDownloadUrl;
    public String sha256;
    public long fileSizeBytes;
    public String changelog;
    public String errorMessage;
}
