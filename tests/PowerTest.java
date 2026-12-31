import com.zeshan.securesnap.*;
class PowerTest {
    static int n;
    static void check(boolean value){n++; if(!value)throw new AssertionError("check "+n);}
    public static void main(String[] args){
        for(PowerMode mode:PowerMode.values()){
            for(int i=0;i<16;i++){
                boolean awake=(i&1)>0, locked=(i&2)>0, saver=(i&4)>0, follow=(i&8)>0;
                Policy p=new Policy(mode,follow,true,true);
                WatchPlan result=p.plan(awake,locked,saver);
                boolean economy=mode==PowerMode.ECONOMY || (follow && saver);
                if(mode==PowerMode.FULL && !economy)check(result==WatchPlan.BOTH);
                else if(locked || !awake)check(result==WatchPlan.SLEEP);
                else check(result==(economy?WatchPlan.KEYS:WatchPlan.BOTH));
            }
        }
        int i=0;
        for(long delay:new long[]{3000,6000,12000,24000,48000,60000,60000})
            check(Policy.Companion.backoff(i++)==delay);
        check(Policy.Companion.today(12000,4000,66000)==16000);
        check(Policy.Companion.today(0,90000,5000)==5000);
        check(Policy.Companion.today(20,-10,5000)==20);
        for(int[] row:new int[][]{{15,720,3},{20,1080,6},{30,1080,10}}){
            VideoPreset p=VideoPreset.Companion.forRate(row[0]);
            check(p.getWidth()==row[1] && p.getMbps()==row[2]);
        }
        System.out.println(n+" power checks passed");
    }
}
