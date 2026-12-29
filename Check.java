package ee.studio;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

final class Check {
    private static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("Check "+(checks+1));checks++;}
    static byte[] box(String type,byte[] content)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(8+content.length);
        out.writeBytes(type);
        out.write(content);
        return bytes.toByteArray();
    }
    static String read(Path path,byte[] content)throws IOException{
        Files.write(path,content);
        try(var file=new FileInputStream(path.toFile())){return Mp4Tag.read(file.getChannel(),0,-1);}
    }
    public static void main(String[] args)throws Exception{
        String canonical="https://www.tiktok.com/@example.test/video/1234567890123456789";
        for(String url:new String[]{"https://vm.tiktok.com/Ab1/","https://vt.tiktok.com/Z_123-4/",
                "https://www.tiktok.com/music/test-123",canonical})
            check(SoundLink.parse("A video "+url+"?social=123 !").equals(url));
        check(SoundLink.parse("✂("+canonical+").").equals(canonical));
        check(SoundLink.parse(null).isEmpty());
        for(String url:new String[]{"http://vt.tiktok.com/a1/","https://tiktok.com.bad.com/t/Ab1/",
                "https://x@tiktok.com/t/Ab1/","https://tiktok.com:8080/video/123",
                "https://evil.tiktok.com/@bad/video/123","https://vt.tiktok.com/abc/../123",
                "https://www.tiktok.com/@xx/video/123/fake","https://www.tiktok.com/redirect",
                "https://vm.tiktok.com/%2F%2Fevil.com","https://vt.tiktok.com/","https://www.tiktok.com.evil.com/video/123",
                "https://tiktok.com\\@another.example/t/ABC/","file:///video/123","content://media/video/123"}){
            check(SoundLink.clean(url).isEmpty());check(SoundLink.id(url).isEmpty());
        }
        check(SoundLink.id("https://www.tiktok.com/music/son-original-123?x=1").equals("123"));
        check(SoundLink.id("https://vm.tiktok.com/Ab1/?x").equals("Ab1"));
        check(SoundLink.id("https://www.tiktok.com/t/Z123/").equals("Z123"));
        check(SoundLink.id(canonical).equals("1234567890123456789"));
        check(SoundLink.shortUrl(SoundLink.clean("https://vt.tiktok.com/ab")));
        check(!SoundLink.shortUrl(SoundLink.clean(canonical+"/?a=1")));
        check(SoundLink.matches("123","123.MP4"));
        check(SoundLink.matches("123","123.m4a"));
        check(SoundLink.matches("123","123.MOV"));
        check(!SoundLink.matches("123","123.mp3"));
        check(!SoundLink.matches("123","1234.mp4"));
        check(!SoundLink.matches("123","123.mp4.exe"));
        check(!SoundLink.matches("",".m4a"));
        check(!SoundLink.matches("Ab1","ab1.mp4"));

        Path tmp=Files.createTempFile("studio-check-",".mp4");
        try{
            String vid="v0"+"1".repeat(30);
            byte[] tag=("\0vid:"+vid+"\0").getBytes(StandardCharsets.ISO_8859_1);
            byte[] complete=box("moov",box("udta",box("meta",tag)));
            check(read(tmp,complete).equals(vid));
            check(read(tmp,box("mdat",tag)).isEmpty());
            check(read(tmp,box("moov",box("mdat",tag))).isEmpty());
            check(read(tmp,box("moov",box("meta",("vid:"+vid+"x").getBytes()))).isEmpty());
            check(read(tmp,new byte[]{0,0,0,1,1,1,1,1}).isEmpty());
            for(int i=0;i<complete.length;i++)check(read(tmp,java.util.Arrays.copyOf(complete,i)).isEmpty());
            try(var out=new RandomAccessFile(tmp.toFile(),"rw")){
                out.setLength(0);out.writeInt(1048576);out.writeBytes("mdat");
                out.seek(1048576);out.write(complete);
            }
            try(var file=new FileInputStream(tmp.toFile())){
                check(Mp4Tag.read(file.getChannel(),0,-1).equals(vid));
                check(Mp4Tag.read(file.getChannel(),1048576,complete.length).equals(vid));
                check(Mp4Tag.read(file.getChannel(),1048576,complete.length-1).isEmpty());
            }
        }finally{Files.deleteIfExists(tmp);}
        System.out.println(checks+" link and MP4 checks passed");
    }
}

