package com.mkservice.mkoperation.service;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Bounded EXIF orientation reader. All other upload metadata is discarded. */
final class ImageOrientation {
    private ImageOrientation() { }
    static int read(byte[] data) {
        if (data.length<4 || (data[0]&255)!=255 || (data[1]&255)!=216) { return 1; }
        try {
            int offset=2;
            while (offset+4<=data.length && (data[offset]&255)==255) {
                int marker=data[offset+1]&255;
                if (marker==218 || marker==217) { break; }
                int length=((data[offset+2]&255)<<8)|(data[offset+3]&255);
                if (length<2 || offset+2L+length>data.length) { break; }
                if (marker==225 && length>=16 && data[offset+4]=='E' && data[offset+5]=='x'
                        && data[offset+6]=='i' && data[offset+7]=='f' && data[offset+8]==0 && data[offset+9]==0) {
                    var tiff=ByteBuffer.wrap(data,offset+10,length-8).slice();
                    if (tiff.get(0)=='I' && tiff.get(1)=='I') { tiff.order(ByteOrder.LITTLE_ENDIAN); }
                    else if (tiff.get(0)=='M' && tiff.get(1)=='M') { tiff.order(ByteOrder.BIG_ENDIAN); }
                    else { return 1; }
                    if (Short.toUnsignedInt(tiff.getShort(2))!=42) { return 1; }
                    long directory=Integer.toUnsignedLong(tiff.getInt(4));
                    if (directory<8 || directory+2>tiff.limit()) { return 1; }
                    int entries=Short.toUnsignedInt(tiff.getShort((int)directory));
                    for (int i=0;i<entries;i++) {
                        long position=directory+2+12L*i;
                        if (position+12>tiff.limit()) { return 1; }
                        int p=(int)position;
                        if (Short.toUnsignedInt(tiff.getShort(p))==0x112 && tiff.getShort(p+2)==3 && tiff.getInt(p+4)==1) {
                            int orientation=Short.toUnsignedInt(tiff.getShort(p+8));
                            return orientation>=1&&orientation<=8?orientation:1;
                        }
                    }
                }
                offset+=length+2;
            }
        } catch (IndexOutOfBoundsException exception) { return 1; }
        return 1;
    }
    static BufferedImage apply(BufferedImage source,int orientation) {
        if (orientation<=1 || orientation>8) { return source; }
        int width=source.getWidth(),height=source.getHeight();
        var target=new BufferedImage(orientation>=5?height:width,orientation>=5?width:height,
                source.getColorModel().hasAlpha()?BufferedImage.TYPE_INT_ARGB:BufferedImage.TYPE_INT_RGB);
        for (int y=0;y<height;y++) { for (int x=0;x<width;x++) {
            int tx=x,ty=y;
            switch (orientation) {
                case 2 -> tx=width-1-x;
                case 3 -> { tx=width-1-x;ty=height-1-y; }
                case 4 -> ty=height-1-y;
                case 5 -> { tx=y;ty=x; }
                case 6 -> { tx=height-1-y;ty=x; }
                case 7 -> { tx=height-1-y;ty=width-1-x; }
                case 8 -> { tx=y;ty=width-1-x; }
                default -> { }
            }
            target.setRGB(tx,ty,source.getRGB(x,y));
        }}
        return target;
    }
}
