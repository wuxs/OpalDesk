import test from 'node:test';
import assert from 'node:assert/strict';
import { chapterProgress, chapterWeights, damp, scenePresence } from './motion.js';
import { makeWorkspaceCanvas, makePhoneCanvas, workspaceHit } from './workspace_texture.js';

test('uneven chapter heights use actual scroll anchors', () => {
  const anchors=[0,800,2100,3000];
  assert.equal(chapterProgress(800,anchors),1);
  assert.equal(chapterProgress(1450,anchors),1.5);
  assert.equal(chapterProgress(9999,anchors),3);
});
test('continuous chapter blending has no empty or overshooting frame', () => {
  for(let p=0;p<=5;p+=.01){
    const weights=chapterWeights(p,6);
    assert.ok(Math.abs(weights.reduce((a,b)=>a+b,0)-1)<1e-9);
    assert.ok(weights.every(w=>w>=0&&w<=1));
  }
  assert.equal(scenePresence(0),1);
  assert.equal(scenePresence(1),0);
  assert.ok(Math.abs(damp(damp(0,1,.05),1,.05)-damp(0,1,.1))<1e-9);
});
// Exercise the procedural layout and hit geometry without depending on WebGL.
function mockCanvas() {
  const gradient={addColorStop(){}};
  const ctx=new Proxy({}, {get:(o,k)=>o[k]??(k==='createLinearGradient'||k==='createRadialGradient'?()=>gradient:()=>{})});
  return {width:0,height:0,getContext:()=>ctx};
}
globalThis.document={createElement:mockCanvas};
const hitAt=(canvas,x,y)=>workspaceHit(canvas,x/canvas.width,1-y/canvas.height);
test('generated stage, launcher, Dock and split divider share the rendered coordinates',()=>{
  const stage=makeWorkspaceCanvas('stage',false,'zh');
  assert.deepEqual(hitAt(stage,105,665)?.action,'picker');
  assert.equal(hitAt(stage,105,150)?.action,'app');
  assert.equal(hitAt(stage,926,850)?.value,'desktop');
  const picker=makeWorkspaceCanvas('stage',true,'en',{picker:true});
  assert.equal(hitAt(picker,600,400)?.value,1);
  assert.equal(hitAt(picker,980,274)?.value,false);
  assert.equal(hitAt(picker,105,150),null);
  const split=makeWorkspaceCanvas('split',false,'en',{ratio:.6});
  assert.equal(hitAt(split,942,445)?.action,'divider');
});
test('all generated modes render with both themes and languages',()=>{
  for(const mode of ['desktop','stage','split'])
    for(const light of [true,false])
      for(const lang of ['zh','en'])
        for(let active=0;active<4;active++){
          const c=makeWorkspaceCanvas(mode,light,lang,{active,ratio:.34});
          assert.equal(c.width,1440);
          assert.ok(c.opalHits.length>0);
        }
  assert.equal(makePhoneCanvas('cast',false,'en').height,1200);
});
