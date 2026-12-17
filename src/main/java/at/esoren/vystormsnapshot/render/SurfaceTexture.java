package at.esoren.vystormsnapshot.render;

import at.esoren.vystormsnapshot.camera.internal.Optics;

import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;

/**
 * Immutable texture. {@link #sample(double, double)} is the nearest texel (as in 1.22.0); {@link #sample(double, double,
 * double)} filters it like a mip map: when one photo sample covers many texels (a block far away), it reads the average
 * of those texels instead of one random texel, so distant blocks do not glitter. Averages are taken in linear light and
 * weighted by alpha. Image dimensions are checked before decoding.
 * Any thread. Internal, not API.
 */
public final class SurfaceTexture {
    final int width,height;
    private final int[] pixels;
    /** Mip levels of the first (square) frame, built on first use: level k is (frame >> k)² texels, level 0 is not stored. */
    private volatile int[][] mips;
    /** Internal, not API. */
    public SurfaceTexture(BufferedImage image) {
        width=image.getWidth();height=image.getHeight();pixels=image.getRGB(0,0,width,height,null,0,width);
    }
    /** A texture from ARGB texels, row by row (generated textures, 1.25.0). */
    SurfaceTexture(int width,int height,int[] argb) {
        if(width<1||height<1||argb.length!=width*height) throw new IllegalArgumentException("texel count");
        this.width=width;this.height=height;this.pixels=argb.clone();
    }
    static SurfaceTexture read(byte[] bytes,int maxDimension) throws IOException {
        try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers=ImageIO.getImageReaders(input);
            if(!readers.hasNext()) throw new IOException("Unsupported texture image");
            ImageReader reader=readers.next();
            try {
                reader.setInput(input);
                int w=reader.getWidth(0),h=reader.getHeight(0);
                if(w<1 || h<1 || w>maxDimension || h>maxDimension) throw new IOException("Texture dimensions exceed limit");
                return new SurfaceTexture(reader.read(0));
            } finally {reader.dispose();}
        }
    }
    int pixel(int x,int y) {return pixels[Math.clamp(y,0,height-1)*width+Math.clamp(x,0,width-1)];}
    /** Internal, not API. */
    public int sample(double u,double v) {return pixel((int)(Math.clamp(u,0,0.999999)*width),(int)(Math.clamp(v,0,0.999999)*Math.min(width,height)));}

    /** Side of the first frame in texels (animated textures are a vertical strip of square frames). */
    int frame() {return Math.min(width,height);}

    /**
     * Texel at (u, v) for a sample that covers {@code texels} texels across: up to 2 the nearest texel (exactly
     * {@link #sample(double, double)}), above that a blend of the two nearest mip levels.
     * Internal, not API.
     */
    public int sample(double u,double v,double texels) {
        if(!(texels>2)) return sample(u,v);
        int[][] levels=levels();
        // half a level sharper than the textbook choice: two samples per pixel already calm the rest
        double level=Math.log(texels)/Math.log(2)-0.5;
        int max=levels.length;
        if(level>=max) return levelSample(levels,max,u,v);
        int low=(int)level;
        double t=level-low;
        int a=low==0?sample(u,v):levelSample(levels,low,u,v), b=levelSample(levels,low+1,u,v);
        return mix(a,b,t);
    }

    private int levelSample(int[][] levels,int level,double u,double v) {
        int size=Math.max(1,frame()>>level);
        int[] data=levels[level-1];
        return data[(int)(Math.clamp(v,0,0.999999)*size)*size+(int)(Math.clamp(u,0,0.999999)*size)];
    }

    private int[][] levels() {
        int[][] built=mips;
        if(built!=null) return built;
        int size=frame(), count=0;
        for(int s=size;s>1;s>>=1) count++;
        built=new int[count][];
        int[] previous=null;
        int prevSize=size;
        for(int k=0;k<count;k++) {
            int s=Math.max(1,prevSize>>1);
            int[] out=new int[s*s];
            for(int y=0;y<s;y++) for(int x=0;x<s;x++) {
                double r=0,g=0,b=0,a=0;
                for(int dy=0;dy<2;dy++) for(int dx=0;dx<2;dx++) {
                    int sx=Math.min(prevSize-1,x*2+dx), sy=Math.min(prevSize-1,y*2+dy);
                    int argb=previous==null?pixels[sy*width+sx]:previous[sy*prevSize+sx];
                    double alpha=(argb>>>24)/255.0;
                    r+=Light.linear(argb>>16&255)*alpha; g+=Light.linear(argb>>8&255)*alpha; b+=Light.linear(argb&255)*alpha; a+=alpha;
                }
                out[y*s+x]=a<=0?0:((int)Math.round(a/4*255)<<24)|(Light.srgb(r/a)<<16)|(Light.srgb(g/a)<<8)|Light.srgb(b/a);
            }
            built[k]=out;
            previous=out;
            prevSize=s;
        }
        mips=built;
        return built;
    }

    /** Alpha-weighted blend of two ARGB texels in linear light, {@code t} = 0 gives {@code a}. */
    static int mix(int a,int b,double t) {
        double wa=(a>>>24)/255.0*(1-t), wb=(b>>>24)/255.0*t, w=wa+wb;
        int alpha=(int)Math.round(((a>>>24)*(1-t)+(b>>>24)*t));
        if(w<=0) return alpha<<24;
        int r=Light.srgb((Light.linear(a>>16&255)*wa+Light.linear(b>>16&255)*wb)/w);
        int g=Light.srgb((Light.linear(a>>8&255)*wa+Light.linear(b>>8&255)*wb)/w);
        int bl=Light.srgb((Light.linear(a&255)*wa+Light.linear(b&255)*wb)/w);
        return (alpha<<24)|(r<<16)|(g<<8)|bl;
    }

    static int composite(int argb,int background,int tint,boolean tinted) {
        int rgb=argb&0xffffff;
        if(tinted) rgb=(((rgb>>16&255)*(tint>>16&255)/255)<<16)|(((rgb>>8&255)*(tint>>8&255)/255)<<8)|((rgb&255)*(tint&255)/255);
        return Optics.blend(background,rgb,(argb>>>24)/255.0);
    }
}
