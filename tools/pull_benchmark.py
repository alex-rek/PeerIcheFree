"""Read only this debug app's benchmark report from an explicitly selected Android device."""
import argparse,hashlib,json,pathlib,re,shutil,subprocess,sys,time
sys.stdout.reconfigure(encoding='utf-8')
p=argparse.ArgumentParser()
p.add_argument('--serial',required=True)
p.add_argument('--adb',default=shutil.which('adb') or 'adb')
a=p.parse_args()
root=pathlib.Path(__file__).resolve().parents[1]
adb=[a.adb,'-s',a.serial,'exec-out','run-as','com.arcticfoxapps.peerichefree.diagnostics','cat']
def read_json(path):
 for attempt in range(3):
  raw=subprocess.check_output(adb+[path])
  try: return raw,json.loads(raw)
  except json.JSONDecodeError:
   if attempt==2: raise
   time.sleep(0.5)
_,state=read_json('files/benchmarks/status.json')
if state.get('state')!='complete': raise SystemExit('Benchmark is not complete: '+json.dumps(state,ensure_ascii=False))
name=state['message']
if not re.fullmatch(r'benchmark-[0-9]{8}-[0-9]{6}-[0-9]{3}\.json',name): raise SystemExit('Unexpected report name')
raw,report=read_json('files/benchmarks/'+name)
if report.get('status')!='complete' or report.get('protocol') not in {'peerichefree-subtitles-v1','peerichefree-subtitles-video-v1'}: raise SystemExit('Unexpected report protocol/status')
fixture=(root/'diagnostics/src/main/assets/benchmark-en.tsv').read_bytes()
if report['corpusSha256']!=hashlib.sha256(fixture).hexdigest(): raise SystemExit('Corpus does not match checked-out fixture')
if len(report['passes'])!=3: raise SystemExit('Incomplete pass set')
for run in report['passes']:
 if len(run['batchTimesMs'])!=30 or not run['memorySamples']: raise SystemExit('Incomplete batch/memory records')
out=root/'artifacts/benchmarks'/name
out.parent.mkdir(parents=True,exist_ok=True)
out.write_bytes(raw)
print(out)
print(report['manufacturer'],report['model'],report['android'])
for run in report['passes']:
 print(json.dumps({k:run[k] for k in ['pass','kind','elapsedMs','cuesPerSecond','firstBatchMs','medianBatchMs','p95BatchMs','maxBatchMs','sampledPeakPssKiB','sampleCount']},ensure_ascii=False))
