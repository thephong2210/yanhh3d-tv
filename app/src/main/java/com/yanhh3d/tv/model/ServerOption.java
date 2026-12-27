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
        this.label = label == null ? "" : label.replaceAll("(?i)\\b4k\\b", "4K");
        String lowerType = this.type.toLowerCase(Locale.ROOT);
        String lowerLabel = this.label.toLowerCase(Locale.ROOT);
        String lower = lowerType + " " + lowerLabel;
        this.dubbed = lowerType.matches(".*(?:^|[^a-z0-9]|4k|tik)tm(?:[^a-z0-9]|\\d+|$).*")
                || lowerLabel.matches(".*(?:^|[^a-z0-9])tm(?:[^a-z0-9]|\\d+|$).*")
                || lower.contains("thuyết minh")
                || lower.contains("thuyet minh")
                || lower.contains("thuyetminh");
        this.ultraHd = lower.contains("4k");
        this.v2 = lowerType.endsWith("_v2")
                || "pro".equals(lowerType)
                || "pro_tm".equals(lowerType)
                || lowerLabel.matches(".*\\bv2\\b.*");
    }
}
