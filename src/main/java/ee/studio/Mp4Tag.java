package ee.studio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Inspect just MP4 metadata. Skip sample data by box length, even in large videos. */
final class Mp4Tag {
    private static final int MOOV=0x6d6f6f76, UDTA=0x75647461, META=0x6d657461;
    private static final Pattern VID=Pattern.compile("(?:^|\\x00)vid:(v[A-Za-z0-9]{31})(?![A-Za-z0-9])");
    static String read(FileChannel channel,long start,long size)throws IOException{
        long end=channel.size();
        if(start<0 || start>end)return "";
        if(size>=0 && size<end-start)end=start+size;
        return readBoxes(channel,start,end,0);
    }
    private static String readBoxes(FileChannel ch,long pos,long end,int depth)throws IOException{
        ByteBuffer header=ByteBuffer.allocate(8);
        for(int box=0;box<256 && end-pos>=8;box++){
            fill(ch,header,pos);
            long length=Integer.toUnsignedLong(header.getInt());
            int type=header.getInt();
            int bytes=8;
            if(length==1){
                if(end-pos<16)return "";
                fill(ch,header,pos+8);
                length=header.getLong();
                bytes=16;
            }else if(length==0)length=end-pos;
            if(length<bytes || length>end-pos)return "";
            if((depth==0 && type==MOOV) || (depth==1 && type==UDTA)){
                String tag=readBoxes(ch,pos+bytes,pos+length,depth+1);
                if(!tag.isEmpty())return tag;
            }else if(depth>0 && type==META && length>bytes && length<=262144){
                ByteBuffer data=ByteBuffer.allocate((int)length-bytes);
                fill(ch,data,pos+bytes);
                Matcher match=VID.matcher(StandardCharsets.ISO_8859_1.decode(data));
                if(match.find())return match.group(1);
            }
            pos+=length;
        }
        return "";
    }
    private static void fill(FileChannel ch,ByteBuffer data,long pos)throws IOException{
        data.clear();
        while(data.hasRemaining()){
            int n=ch.read(data,pos);
            if(n<=0)throw new IOException("Incomplete MP4 box");
            pos+=n;
        }
        data.flip();
    }
}
