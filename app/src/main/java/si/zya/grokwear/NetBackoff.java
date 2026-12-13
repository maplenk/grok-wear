package si.zya.grokwear;

/** Spread retries across the upper half of the delay window after a network outage. */
final class NetBackoff {
    private NetBackoff(){}
    static long delay(int step,long base,long cap,double factor,double random){
        double window=Math.min(cap,base*Math.pow(factor,Math.max(0,Math.min(20,step))));
        return Math.max(1,Math.round(window*(0.5+0.5*random)));
    }
    static long voice(int attempt,long base,boolean networkBack,double random){
        if(networkBack||attempt<=0)return 0;
        return delay(attempt-1,base,10000,1.5,base<=50?1:random);
    }
}
