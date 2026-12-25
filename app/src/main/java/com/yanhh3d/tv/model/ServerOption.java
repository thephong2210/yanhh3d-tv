package com.yanhh3d.tv.model;

import java.io.Serializable;
import java.util.Locale;

public class ServerOption implements Serializable {
    public final String type;
    public final String label;
    public final boolean dubbed;
    public final boolean ultraHd;
    public final boolean v2;

    public ServerOption(String type, String label) {
        this.type = type == null ? "" : type;
        this.label = label == null ? "" : label;
        String lowerType = this.type.toLowerCase(Locale.ROOT);
        String lowerLabel = this.label.toLowerCase(Locale.ROOT);
        String lower = lowerType + " " + lowerLabel;
        this.dubbed = lower.contains("tm") || lower.contains("thuyết minh") || lower.contains("thuyet minh");
        this.ultraHd = lower.contains("4k");
        this.v2 = lowerType.endsWith("_v2")
                || "pro".equals(lowerType)
                || "pro_tm".equals(lowerType)
                || lowerLabel.matches(".*\\bv2\\b.*");
    }
}
