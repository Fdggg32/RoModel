"""Rebuild checked-in Vulkan modules, validating the ES 3 versions too."""
from pathlib import Path
import tempfile, subprocess, os
root = Path(__file__).resolve().parents[1]
src = root / 'shaders'
out = root / 'assets' / 'spirv'
out.mkdir(parents=True, exist_ok=True)
glslang = os.environ.get("GLSLANG", "glslangValidator")
for program in ("ground", "mesh", "depth", "hud"):
    for stage in ("vert", "frag"):
        name=f"{program}.{stage}"
        obj=stage=="vert" and program in ("depth","mesh")
        body=('#define OBJECT\n' if obj else '') + ('#define DEPTH\n' if name=="depth.vert" else '')
        body += (src/'common.glsl').read_text()
        if name in ("ground.frag","mesh.frag"):
            body += (src/'light.glsl').read_text()
        body += (src/('mesh.vert' if name=="depth.vert" else name)).read_text()
        with tempfile.TemporaryDirectory() as d:
            f=Path(d)/name
            f.write_text('#version 300 es\n'+body)
            subprocess.run([glslang,str(f)],check=True)
            f.write_text('#version 450\n'+body)
            subprocess.run([glslang,'-V','-o',str(out/(name+'.spv')),str(f)],check=True)
