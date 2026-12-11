"""Create an original local test-pattern clip; FFmpeg is a build tool, never an app dependency."""
import argparse,hashlib,json,pathlib,subprocess,sys
root=pathlib.Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser();p.add_argument('--ffmpeg');a=p.parse_args()
if a.ffmpeg: exe=a.ffmpeg
else:
 sys.path.insert(0,str(root/'artifacts/benchmark-tools'))
 import imageio_ffmpeg
 exe=imageio_ffmpeg.get_ffmpeg_exe()
out=root/'artifacts/fixtures/benchmark-video.mp4';out.parent.mkdir(parents=True,exist_ok=True)
args=[exe,'-y','-f','lavfi','-i','testsrc2=size=1920x1080:rate=30','-f','lavfi','-i','sine=frequency=440:sample_rate=48000','-t','20','-c:v','libx264','-preset','veryfast','-profile:v','high','-level:v','4.0','-pix_fmt','yuv420p','-b:v','4M','-maxrate','4M','-bufsize','8M','-g','60','-c:a','aac','-ac','2','-b:a','128k','-movflags','+faststart','-shortest',str(out)]
subprocess.run(args,check=True,stdout=subprocess.DEVNULL,stderr=(out.parent/'encode.log').open('w'))
meta={'file':out.name,'sha256':hashlib.sha256(out.read_bytes()).hexdigest(),'bytes':out.stat().st_size,'width':1920,'height':1080,'fps':30,'seconds':20,'video':'H264 high level4 yuv420p target4Mbps','audio':'AAC stereo 48kHz 128kbps','source':'original FFmpeg testsrc2 and sine generators','command':args[1:]}
(out.parent/'benchmark-video.json').write_text(json.dumps(meta,indent=2),encoding='utf-8')
print(json.dumps(meta,indent=2))
