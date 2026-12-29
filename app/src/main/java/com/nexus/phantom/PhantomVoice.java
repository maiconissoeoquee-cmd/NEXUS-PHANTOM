package com.nexus.phantom;
import java.util.Arrays;

/** Voz em tempo real, PCM 16-bit mono. */
public final class PhantomVoice {
    public enum Profile {
        PHANTOM(-4, .86, 55, .14, 1.8, 4, 3),
        CYBER(-1, .95, 90, .40, 2.2, 0, 5),
        OVERLORD(-7, .80, 35, .18, 2.8, 5, 5);
        final double semi, formant, ringHz, mix, drive, low, pres;
        Profile(double s, double f, double h, double m, double d, double l, double p) {
            semi=s; formant=f; ringHz=h; mix=m; drive=d; low=l; pres=p;
        }
    }
    private static final int N=1024, HOP=256, H=N/2, LAT=N-HOP;
    private final double rate, atk, rel;
    private final double[] win=new double[N], in=new double[N], ola=new double[N], out=new double[HOP],
        re=new double[N], im=new double[N], last=new double[H+1], sum=new double[H+1],
        mag=new double[H+1], freq=new double[H+1], env=new double[H+1],
        noise=new double[H+1], ex=new double[H+1], exF=new double[H+1], comb;
    private int fill=LAT, pos;
    private double ratio, formant, ringHz, mix, drive, ring, lfo, level, lim=1;
    private final Biquad hp=new Biquad(), low=new Biquad(), pres=new Biquad();

    public PhantomVoice(int sampleRate) {
        rate=sampleRate; atk=1-Math.exp(-1/(rate*.005)); rel=1-Math.exp(-1/(rate*.08));
        comb=new double[(int)(rate*.02)];
        for(int i=0;i<N;i++) win[i]=.5-.5*Math.cos(2*Math.PI*i/N);
        Arrays.fill(noise,1e9);
        double w=2*Math.PI*70/rate, c=Math.cos(w), a=Math.sin(w)/1.414;
        hp.set((1+c)/2,-(1+c),(1+c)/2,1+a,-2*c,1-a);
        setProfile(Profile.PHANTOM,1f);
    }
    public synchronized void setProfile(Profile p,float intensity) {
        double k=Math.max(0,Math.min(1,intensity));
        ratio=Math.pow(2,p.semi*k/12); formant=1+(p.formant-1)*k;
        ringHz=p.ringHz; mix=p.mix*k; drive=1+(p.drive-1)*k;
        double A=Math.pow(10,p.low*k/40), w=2*Math.PI*160/rate, c=Math.cos(w),
            q=2*Math.sqrt(A)*Math.sin(w)*.707;
        low.set(A*((A+1)-(A-1)*c+q),2*A*((A-1)-(A+1)*c),A*((A+1)-(A-1)*c-q),
            (A+1)+(A-1)*c+q,-2*((A-1)+(A+1)*c),(A+1)+(A-1)*c-q);
        A=Math.pow(10,p.pres*k/40); w=2*Math.PI*2800/rate; c=Math.cos(w);
        double al=Math.sin(w)/1.8;
        pres.set(1+al*A,-2*c,1-al*A,1+al/A,-2*c,1-al/A);
    }
    public synchronized void process(short[] pcm,int count) {
        if(count<0 || count>pcm.length) throw new IllegalArgumentException("Invalid PCM sample count");
        for(int i=0;i<count;i++) {
            in[fill]=pcm[i]/32768.0;
            double x=out[fill-LAT];
            if(++fill==N){frame();fill=LAT;}
            pcm[i]=(short)Math.round(effects(x)*32767);
        }
    }
    private void frame() {
        for(int k=0;k<N;k++){re[k]=in[k]*win[k];im[k]=0;}
        System.arraycopy(in,HOP,in,0,LAT); fft(re,im,false);
        double step=2*Math.PI*HOP/N;
        for(int k=0;k<=H;k++){
            double m=Math.hypot(re[k],im[k]), ph=Math.atan2(im[k],re[k]), d=ph-last[k]-k*step;
            last[k]=ph; d-=2*Math.PI*Math.rint(d/(2*Math.PI));
            freq[k]=k+d/step; noise[k]=Math.min(noise[k]*1.002+1e-7,m);
            mag[k]=m*Math.max(.12,1-2*noise[k]/(m+1e-9));
        }
        for(int k=0;k<=H;k++){
            double s=0; int a=Math.max(0,k-6), b=Math.min(H,k+6);
            for(int j=a;j<=b;j++) s+=mag[j];
            env[k]=s/(b-a+1)+1e-9;
        }
        Arrays.fill(ex,0);
        for(int k=0;k<=H;k++){
            int j=(int)Math.round(k*ratio);
            if(j<=H && mag[k]/env[k]>ex[j]){ex[j]=mag[k]/env[k];exF[j]=freq[k]*ratio;}
        }
        for(int j=0;j<=H;j++){
            double p=j/formant; int a=(int)p;
            double m=ex[j]*(a<H?env[a]+(env[a+1]-env[a])*(p-a):0);
            sum[j]=(sum[j]+step*(ex[j]>0?exF[j]:j))%(2*Math.PI);
            re[j]=m*Math.cos(sum[j]); im[j]=m*Math.sin(sum[j]);
        }
        for(int j=1;j<H;j++){re[N-j]=re[j];im[N-j]=-im[j];}
        im[0]=0;im[H]=0;fft(re,im,true);
        for(int k=0;k<N;k++) ola[k]+=re[k]*win[k]/(N*1.5);
        System.arraycopy(ola,0,out,0,HOP); System.arraycopy(ola,HOP,ola,0,LAT);
        Arrays.fill(ola,LAT,N,0);
    }
    private double effects(double x) {
        x=pres.run(low.run(hp.run(x))); x=Math.tanh(drive*x)/Math.sqrt(drive);
        ring=(ring+2*Math.PI*ringHz/rate)%(2*Math.PI);
        x*=1-mix+mix*Math.sin(ring);
        lfo=(lfo+2*Math.PI*.4/rate)%(2*Math.PI);
        double r=(pos-rate*(.005+.0015*Math.sin(lfo))+comb.length)%comb.length;
        int a=(int)r;
        double delayed=comb[a]+(comb[(a+1)%comb.length]-comb[a])*(r-a);
        comb[pos]=x; pos=(pos+1)%comb.length; x+=delayed*mix;
        double v=Math.abs(x); level+=(v-level)*(v>level?atk:rel);
        if(level>.2)x*=Math.pow(level/.2,-.7);
        x*=1.6;
        double target=Math.min(1,.89/(Math.abs(x)+1e-9));
        lim=target<lim?target:lim+(target-lim)*rel;
        return x*lim;
    }
    private static final class Biquad {
        double b0=1,b1,b2,a1,a2,z1,z2;
        void set(double x,double y,double z,double a,double b,double c){
            b0=x/a;b1=y/a;b2=z/a;a1=b/a;a2=c/a;
        }
        double run(double x){
            double y=b0*x+z1; z1=b1*x-a1*y+z2; z2=b2*x-a2*y; return y;
        }
    }
    private static void fft(double[] r,double[] i,boolean inverse) {
        int n=r.length;
        for(int a=1,b=0;a<n;a++){
            int bit=n>>1; for(; (b&bit)!=0;bit>>=1)b^=bit; b^=bit;
            if(a<b){double t=r[a];r[a]=r[b];r[b]=t;t=i[a];i[a]=i[b];i[b]=t;}
        }
        for(int len=2;len<=n;len<<=1){
            double ang=(inverse?2:-2)*Math.PI/len,wr=Math.cos(ang),wi=Math.sin(ang);
            for(int s=0;s<n;s+=len){
                double cr=1,ci=0;
                for(int k=0;k<len/2;k++){
                    int u=s+k,v=u+len/2;
                    double tr=r[v]*cr-i[v]*ci,ti=r[v]*ci+i[v]*cr;
                    r[v]=r[u]-tr;i[v]=i[u]-ti;r[u]+=tr;i[u]+=ti;
                    double t=cr*wr-ci*wi;ci=cr*wi+ci*wr;cr=t;
                }
            }
        }
    }
}
