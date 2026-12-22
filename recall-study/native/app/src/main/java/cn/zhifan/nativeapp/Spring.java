package cn.zhifan.nativeapp;

/**
 * Closed-form spring from StudyGlassEngine.stepSpring (MIT, see THIRD_PARTY_NOTICES).
 * Use logical pixels for travel, normalized units for pressure. The caller passes
 * actual frame deltas in seconds. Reversing a spring retains its current position.
 */
final class Spring {
    double x,v;
    void snap(double value){x=value;v=0;}

    boolean step(double target,double omega,double zeta,double seconds){
        double d=x-target;
        if(zeta>.9995){
            double b=v+omega*d;
            double e=Math.exp(-omega*seconds);
            x=target+(d+b*seconds)*e;
            v=(v-omega*b*seconds)*e;
        }else{
            double wd=omega*Math.sqrt(1-zeta*zeta);
            double b=(v+zeta*omega*d)/wd;
            double e=Math.exp(-zeta*omega*seconds);
            double cos=Math.cos(wd*seconds),sin=Math.sin(wd*seconds);
            double displacement=(d*cos+b*sin)*e;
            x=target+displacement;
            v=e*wd*(b*cos-d*sin)-zeta*omega*displacement;
        }
        double scale=Math.max(1,Math.abs(target));
        boolean done=Math.abs(x-target)<.0005*scale&&Math.abs(v)<.005*scale;
        if(done)snap(target);
        return !done;
    }

    /** Coupled position and magnification from the 1.7.1 navigation adapter. */
    static final class Travel {
        final Spring travel=new Spring(),lift=new Spring();
        boolean moving;
        void reset(double position){
            travel.snap(position);lift.snap(0);moving=false;
        }
        boolean step(double target,double width,boolean held,double dt){
            if(!held&&travel.v*(target-travel.x)<0)travel.v=0;
            boolean sliding=travel.step(target,held?40:24,held?.999:.87,dt);
            double remaining=Math.abs(target-travel.x)/Math.max(1,width);
            double pressure=held?1:Math.max(0,Math.min(1,(remaining-.1)*2));
            boolean lifting=lift.step(pressure,held?16:54,held?.6:1,dt);
            if(!held&&remaining<.003&&Math.abs(lift.x)<.018){reset(target);return false;}
            moving=sliding||lifting;
            return moving;
        }
    }
}
