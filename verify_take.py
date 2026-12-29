"""Verify paired synthetic camera output locally. Uses only FFmpeg, ffprobe, Python."""
import json, subprocess, sys
from array import array
from pathlib import Path

def run(*args):
    return subprocess.check_output([str(x) for x in args])

def media(path):
    args = ['ffmpeg','-v','error','-xerror','-i',path]
    run(*args,'-f','null','-')
    streams=json.loads(run('ffprobe','-v','error','-show_streams','-of','json',path))['streams']
    video=next(x for x in streams if x['codec_type']=='video')
    result={k:video[k] for k in ['width','height','nb_frames','duration','avg_frame_rate']}
    result['sha256']=run(*args,'-map','0:v:0','-c','copy','-f','hash','-').decode().strip()
    result['audio_tracks']=len([s for s in streams if s['codec_type']=='audio'])
    return result, streams

def check(prefix):
    first=Path(str(prefix)+'-Original.mp4')
    final=Path(str(prefix)+'-Final.mp4')
    original,_=media(first)
    export,streams=media(final)
    assert original.pop('audio_tracks')==0
    assert export.pop('audio_tracks')==1
    for k in ('width','height'):
        assert original[k]==export[k], 'Video changed: '+k
    # MediaMuxer may round a track end by one tick. Verify every frame time too.
    def times(filename):
        return [float(x) for x in run('ffprobe','-v','error','-select_streams','v:0',
            '-show_entries','packet=pts_time','-of','csv=p=0',filename).splitlines()]
    before,after=times(first),times(final)
    assert len(before)>=len(after)==int(export['nb_frames'])
    # The original keeps the recorder tail. Compare only frames used in the final edit.
    prefix_hash=run('ffmpeg','-v','error','-i',first,'-map','0:v:0','-frames:v',str(len(after)),
        '-c','copy','-f','hash','-').decode().strip()
    assert prefix_hash==export['sha256'], 'Re-encoded or wrong video prefix'
    max_delta=max(abs(t-u) for t,u in zip(before,after))
    assert max_delta<0.00002 and float(original['duration'])>=float(export['duration'])-0.00002
    audio=next(x for x in streams if x['codec_type']=='audio')
    start=float(audio['start_time'])
    duration=float(audio['duration'])
    tail=float(export['duration'])-start-duration
    assert audio['codec_name']=='aac' and abs(duration-8.0)<0.05
    assert -0.05<=tail<0.05, 'Check video tail'
    samples=array('h',run('ffmpeg','-v','error','-i',final,'-vn','-ac','1','-ar','8000','-f','s16le','-'))
    onsets=[]
    prev=False
    for i in range(0,len(samples),80):
        loud=max(map(abs,samples[i:i+80]))>500
        if loud and not prev: onsets.append(round(start+i/8000,4))
        prev=loud
    assert len(onsets)==8 and all(abs(t-onsets[0]-i)<0.05 for i,t in enumerate(onsets)), onsets
    result={'video':export,'max_frame_delta_s':max_delta,'matching_bitstream':True,'omitted_tail_frames':len(before)-len(after),'audio_duration_s':duration,
            'onsets_s':onsets,'silent_tail_s':round(tail,4)}
    print(json.dumps(result,indent=2))
    Path(str(prefix)+'-verification.json').write_text(json.dumps(result,indent=2),encoding='utf-8')

if __name__=='__main__':
    for prefix in sys.argv[1:]: check(prefix)

