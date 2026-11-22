package com.wenqu.core.stats;

import org.apache.commons.math3.stat.correlation.PearsonsCorrelation;
import org.apache.commons.math3.stat.descriptive.moment.Variance;

/**
 * 信度计算。data 的每一行是一份答卷，每一列是一道题，且不含缺失值。
 * 无法计算时（比如方差为 0）返回 NaN，由调用方决定如何展示。
 */
public final class Reliability {

    private Reliability() {}

    public static double cronbachAlpha(double[][] data) {
        int items = data[0].length;
        if (items < 2 || data.length < 2) {
            return Double.NaN;
        }
        Variance variance = new Variance();
        double itemVarianceSum = 0;
        for (int item = 0; item < items; item++) {
            itemVarianceSum += variance.evaluate(column(data, item));
        }
        double totalVariance = variance.evaluate(totals(data, -1));
        if (totalVariance == 0) {
            return Double.NaN;
        }
        return items / (items - 1.0) * (1 - itemVarianceSum / totalVariance);
    }

    /** 校正题总相关：这道题与同组其余题总分的相关。 */
    public static double correctedItemTotal(double[][] data, int item) {
        return correlation(column(data, item), totals(data, item));
    }

    public static double alphaIfDeleted(double[][] data, int item) {
        double[][] reduced = new double[data.length][data[0].length - 1];
        for (int row = 0; row < data.length; row++) {
            int target = 0;
            for (int col = 0; col < data[row].length; col++) {
                if (col != item) {
                    reduced[row][target++] = data[row][col];
                }
            }
        }
        return cronbachAlpha(reduced);
    }

    public static double correlation(double[] left, double[] right) {
        if (left.length < 3) {
            return Double.NaN;
        }
        return new PearsonsCorrelation().correlation(left, right);
    }

    public static double[] column(double[][] data, int item) {
        double[] values = new double[data.length];
        for (int row = 0; row < data.length; row++) {
            values[row] = data[row][item];
        }
        return values;
    }

    /** 每份答卷的总分，excludedItem 为 -1 时不排除任何题。 */
    public static double[] totals(double[][] data, int excludedItem) {
        double[] totals = new double[data.length];
        for (int row = 0; row < data.length; row++) {
            for (int col = 0; col < data[row].length; col++) {
                if (col != excludedItem) {
                    totals[row] += data[row][col];
                }
            }
        }
        return totals;
    }
}
