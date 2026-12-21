package io.github.robotou.ssh;

import java.util.BitSet;
import java.util.regex.Pattern;

/** UTF-16 offsets into one local transcript. Repeated text costs one bit per position. */
final class TranscriptMatches {
    private final BitSet hits=new BitSet();
    private final int length;
    final int count;
    int index,offset;

    TranscriptMatches(String text,String query){
        length=query.length();
        if(length>0){
            var matcher=Pattern.compile(query,Pattern.LITERAL|Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE).matcher(text);
            while(matcher.find()){
                if(Thread.currentThread().isInterrupted())break;
                hits.set(matcher.start());
            }
        }
        count=hits.cardinality();
        index=count;
        offset=hits.length()-1;
    }
    int end(){return offset+length;}
    void step(boolean forward){
        if(count==0)return;
        offset=forward?hits.nextSetBit(offset+1):hits.previousSetBit(offset-1);
        if(offset<0){
            offset=forward?hits.nextSetBit(0):hits.length()-1;
            index=forward?1:count;
        }else index+=forward?1:-1;
    }
}
