package com.shabeebsara.plinth.model;

import java.util.Locale;

/** Display/input units. Internal model unit is the meter. */
public enum Units {
    MM("mm", 0.001), CM("cm", 0.01), M("m", 1.0), FT_IN("ft-in", 0.3048), INCH("in", 0.0254);

    public final String label;
    public final double toMeters;

    Units(String label, double toMeters) {
        this.label = label;
        this.toMeters = toMeters;
    }

    public String format(double meters) {
        if (this == FT_IN) {
            double totalIn = meters / 0.0254;
            boolean neg = totalIn < 0;
            totalIn = Math.abs(totalIn);
            int ft = (int) Math.floor(totalIn / 12 + 1e-9);
            double in = totalIn - ft * 12;
            if (in > 11.995) { ft++; in = 0; }
            String s = ft > 0 ? String.format(Locale.US, "%d' %.2f\"", ft, in) : String.format(Locale.US, "%.2f\"", in);
            return neg ? "-" + s : s;
        }
        double v = meters / toMeters;
        if (this == MM) return String.format(Locale.US, "%.0f mm", v);
        if (this == CM) return String.format(Locale.US, "%.1f cm", v);
        if (this == M) return String.format(Locale.US, "%.3f m", v);
        return String.format(Locale.US, "%.2f in", v);
    }

    /**
     * Parse a length typed by the user. Accepts explicit suffixes (mm, cm, m, ', ") or
     * a bare number in the current unit. Returns meters or NaN.
     */
    public double parse(String s) {
        if (s == null) return Double.NaN;
        s = s.trim().toLowerCase(Locale.US).replace(",", ".");
        if (s.isEmpty()) return Double.NaN;
        try {
            if (s.contains("'") || s.contains("\"")) {
                double total = 0;
                String rest = s;
                int fi = rest.indexOf('\'');
                if (fi >= 0) {
                    total += Double.parseDouble(rest.substring(0, fi).trim()) * 12;
                    rest = rest.substring(fi + 1);
                }
                rest = rest.replace("\"", "").replace("-", " ").trim();
                if (!rest.isEmpty()) total += Double.parseDouble(rest);
                return total * 0.0254;
            }
            if (s.endsWith("mm")) return Double.parseDouble(s.substring(0, s.length() - 2).trim()) * 0.001;
            if (s.endsWith("cm")) return Double.parseDouble(s.substring(0, s.length() - 2).trim()) * 0.01;
            if (s.endsWith("in")) return Double.parseDouble(s.substring(0, s.length() - 2).trim()) * 0.0254;
            if (s.endsWith("ft")) return Double.parseDouble(s.substring(0, s.length() - 2).trim()) * 0.3048;
            if (s.endsWith("m")) return Double.parseDouble(s.substring(0, s.length() - 1).trim());
            double v = Double.parseDouble(s);
            return this == FT_IN ? v * 0.3048 : v * toMeters;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
