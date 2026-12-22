package cn.zhifan.nativeapp;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Plain JVM adapter. Input rows are Hz, target in logical px, held. */
public final class TravelProbe {
    public static void main(String[] args) throws Exception {
        Spring.Travel pair = new Spring.Travel();
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        int previous = 0;
        for (String row; (row = in.readLine()) != null;) {
            String[] fields = row.split(" ");
            int hz = Integer.parseInt(fields[0]);
            if (hz != previous) pair.reset(0);
            previous = hz;
            boolean moving = pair.step(Double.parseDouble(fields[1]), 110, "1".equals(fields[2]), 1.0 / hz);
            System.out.println(pair.travel.x + " " + pair.lift.x + " " + (moving ? 1 : 0));
        }
    }
}
