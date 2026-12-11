"""Pull unmodified paired control/video reports from this debug app only."""
import argparse,hashlib,json,pathlib,re,shutil,subprocess,sys,time
sys.stdout.reconfigure(encoding='utf-8')
p=argparse.ArgumentParser();p.add_argument('--serial',required=True);p.add_argument('--adb',default=shutil.which('adb') or 'adb');a=p.parse_args()
root=pathlib.Path(__file__).resolve().parents[1]
base=[a.adb,'-s',a.serial,'exec-out','run-as','com.arcticfoxapps.peerichefree.diagnostics','cat']
def get(name):
 for attempt in range(3):
  raw=subprocess.check_output(base+['files/benchmarks/'+name])
  try: return raw,json.loads(raw)
  except json.JSONDecodeError:
   if attempt==2: raise
   time.sleep(0.5)
_,seq=get('sequence.json')
if seq.get('state')!='complete': raise SystemExit('Comparison is not complete: '+json.dumps(seq))
out=root/'artifacts/benchmarks';out.mkdir(parents=True,exist_ok=True)
expected=hashlib.sha256((root/'diagnostics/src/main/assets/benchmark-en.tsv').read_bytes()).hexdigest()
for kind in ['control','video']:
 name=seq[kind]
 if not re.fullmatch(r'benchmark-[0-9]{8}-[0-9]{6}-[0-9]{3}\.json',name): raise SystemExit('Invalid report name')
 raw,r=get(name)
 if r['status']!='complete' or r['corpusSha256']!=expected or len(r['passes'])!=3: raise SystemExit('Invalid or incomplete report')
 if kind=='video':
  fixture=json.loads((root/'artifacts/fixtures/benchmark-video.json').read_text(encoding='utf-8'))
  if r['playbackStart']['videoSha256']!=fixture['sha256']: raise SystemExit('Unexpected video fixture')
 (out/name).write_bytes(raw)
 print(kind,out/name)
 for run in r['passes']:
  summary={k:run[k] for k in ['pass','elapsedMs','medianBatchMs','p95BatchMs','sampledPeakPssKiB']}
  if kind=='video':
   before,after=run['playbackStart'],run['playbackEnd']
   summary.update({k:after[k]-before[k] for k in ['renderedFrames','droppedFrames','bufferingMs','repeats']})
   summary['decoder']=after['decoder'];summary['hardwareAccelerated']=after['hardwareAccelerated']
  print(json.dumps(summary,ensure_ascii=False))
(out/'latest-playback-comparison.json').write_text(json.dumps(seq,indent=2),encoding='utf-8')
