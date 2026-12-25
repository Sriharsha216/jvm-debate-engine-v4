"""Colab CPU setup. All downloads go into the selected runtime cache, without sudo."""
import hashlib, json, os, platform, shutil, subprocess, time, urllib.request, uuid
from pathlib import Path

JDK_URL='https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk_x64_linux_hotspot_25.0.5.1_2.tar.gz'
JDK_HASH='760f91b22c3efc9bd1b64ff950598231be82928cc807e30691a0e7a2995a62c0'
OLLAMA_URL='https://github.com/ollama/ollama/releases/download/v0.6.8/ollama-linux-amd64.tgz'
OLLAMA_HASH='9f9ff52b8297d6e40904f22bac09eac587a05111762bf278359621fbdb53dbb9'
MANIFEST_HASH='a8b0c51577010a279d933d14c2a8ab4b268079d44c5c8830c0a93900f1827c67'
REVIEW_HASH='9077fe9d2ae1a4a41a868836b56b8163731a8fe16621397028c2c76f838c6907'
MODEL='qwen2.5:0.5b'

def sha(file):
    h=hashlib.sha256()
    with file.open('rb') as f:
        for chunk in iter(lambda:f.read(1024**2),b''):h.update(chunk)
    return h.hexdigest()

def fetch(url,target,expected):
    if target.is_file() and sha(target)==expected:return
    target.parent.mkdir(parents=True,exist_ok=True)
    tmp=target.with_name(target.name+'.'+uuid.uuid4().hex+'.part')
    try:
        subprocess.run(['curl','-fsSL','--proto','=https','--proto-redir','=https',
                        '--retry','3','--connect-timeout','30','--max-time','900','-o',str(tmp),url],check=True)
        if sha(tmp)!=expected:raise ValueError(f'Download checksum changed for {target.name}')
        tmp.replace(target)
    finally:
        tmp.unlink(missing_ok=True)

def unpack(cache,tag,url,expected,opts):
    path=cache/tag
    if (path/'verified').is_file() and (path/'verified').read_text()==expected:return path
    archive=cache/(tag+'.tgz')
    fetch(url,archive,expected)
    path.mkdir(exist_ok=True)
    subprocess.run(['tar','-xzf',str(archive),'-C',str(path),*opts],check=True)
    (path/'verified').write_text(expected)
    archive.unlink()
    return path

def weights(cache,model,expected):
    family,tag=model.split(':')
    base='https://registry.ollama.ai/v2/library/'+family+'/'
    models=cache/'models'
    manifest=cache/('manifest-'+family+'-'+tag)
    fetch(base+'manifests/'+tag,manifest,expected)
    data=json.loads(manifest.read_bytes())
    for layer in data['layers']+[data['config']]:
        key=layer['digest']
        f=models/'blobs'/key.replace(':','-')
        fetch(base+'blobs/'+key,f,key.split(':')[1])
        if f.stat().st_size!=layer['size']:raise IOError('Incomplete model layer')
    target=models/'manifests/registry.ollama.ai/library'/family/tag
    target.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(manifest,target)
    return models

def tags():
    try:
        with urllib.request.urlopen('http://127.0.0.1:11434/api/tags',timeout=3) as r:
            return {m['name']:m['digest'] for m in json.load(r)['models']}
    except OSError:return None

def prepare(cache,demo=False,two=True):
    if platform.system()!='Linux' or platform.machine()!='x86_64':
        raise RuntimeError('Select an x86-64 Linux CPU runtime')
    cache=Path(cache).resolve()
    cache.mkdir(parents=True,exist_ok=True)
    print('Preparing Java 25',flush=True)
    home=unpack(cache,'temurin-25',JDK_URL,JDK_HASH,['--strip-components=1'])
    os.environ['JAVA_HOME']=str(home)
    subprocess.run([str(home/'bin/java'),'-version'],check=True)
    if demo:return None
    needed={MODEL:MANIFEST_HASH}
    if two:needed['smollm2:135m']=REVIEW_HASH
    available=tags()
    if available is not None:
        if any(available.get(k)!=v for k,v in needed.items()):
            raise RuntimeError('Another Ollama instance is using this port with a different model. Start a fresh Colab CPU runtime.')
        print('Reusing the local Ollama server. Its version will be recorded.',flush=True)
        return None
    print('Preparing Ollama 0.6.8 CPU files',flush=True)
    root=unpack(cache,'ollama-0.6.8',OLLAMA_URL,OLLAMA_HASH,["--exclude=*/cuda*"])
    print('Checking Qwen 2.5 0.5B model layers',flush=True)
    for model,expected in needed.items():
        print('Checking',model,flush=True)
        models=weights(cache,model,expected)
    env=dict(os.environ,OLLAMA_NUM_PARALLEL='1',OLLAMA_MAX_LOADED_MODELS='2',OLLAMA_MODELS=str(models),
             OLLAMA_HOST='127.0.0.1:11434',OLLAMA_NO_CLOUD='1',HOME=str(cache))
    with (cache/'ollama.log').open('ab') as f:
        process=subprocess.Popen([str(root/'bin/ollama'),'serve'],stdout=f,stderr=f,env=env,start_new_session=True)
    for _ in range(100):
        if process.poll() is not None:break
        found=tags() or {}
        if all(found.get(k)==v for k,v in needed.items()):
            print('Model checksum verified. Inference stays in this runtime.',flush=True)
            return process
        time.sleep(.3)
    if process.poll() is None:process.terminate()
    raise RuntimeError('Ollama did not start. Inspect the runtime cache log.')
