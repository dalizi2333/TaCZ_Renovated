// SPDX-License-Identifier: MIT
// Node.js 22.2 or later, no third-party dependencies. See the embedded source notice below.
import assert from 'node:assert/strict';
import { mkdirSync, writeFileSync, existsSync, readFileSync } from 'node:fs';
import { dirname, resolve, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { deflateSync, crc32 } from 'node:zlib';

const notice = `Flywheel / TaCZ development fixture, gear geometry
Adapted from Flywheel testModelMod models/block/cogwheel.json. The source
dimensions and axis rotations are preserved up to a rigid reorientation
and uniform scale, with new UVs and a synthetic texture. No upstream
mod textures or data tables are copied into this pack.

Asset License Notice
====================

The block models in this directory (models/block/cogwheel.json and
models/block/shaftless_cogwheel.json) are adapted from the Extended-Cogwheels
project (https://github.com/Rabbitminers/Extended-Cogwheels), licensed under
the MIT License.

Modifications made for Flywheel's testModelMod:
- Changed parent model from "create:block/large_wheels" to vanilla "block/block"
- Replaced texture references to Create's assets ("create:block/cogwheel_axis",
  "create:block/axis_top") with vanilla "minecraft:block/iron_block"
  (Create's assets are All Rights Reserved and must not be redistributed)
- All other textures reference vanilla Minecraft assets

MIT License

Copyright (c) 2024 Rabbitminers

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.`;

const [steps = '1', gameDir, ...extra] = process.argv.slice(2);
if (!['1','4','16'].includes(steps) || extra.length)
  throw new Error('Usage: node make.mjs [1|4|16] [temporary game directory]');
const n = Number(steps);
const out = gameDir ? resolve(gameDir,'tacz','fwprobe') : resolve(dirname(fileURLToPath(import.meta.url)),'fwprobe');
const marker = 'fwprobe:gear';
const guard = join(out,'FWPROBE.txt');
if (existsSync(out) && (!existsSync(guard) || !readFileSync(guard,'utf8').startsWith(marker+'\n')))
  throw new Error('Refusing to replace an unrelated directory: '+out);

const scale = 0.625, center = [0,4,0];
const round = x => Number(x.toFixed(7));
const mix3 = (a,b,t) => a.map((v,k) => v+(b[k]-v)*t);
const subtract = (a,b) => a.map((v,k) => v-b[k]);
const cross = ([x,y,z],[X,Y,Z]) => [y*Z-z*Y,z*X-x*Z,x*Y-y*X];
const unit = v => v.map(q=>round(q/Math.hypot(...v)));
const panels = [[0,2,3,1],[4,5,7,6],[0,4,6,2],[1,3,7,5],[0,1,5,4],[2,6,7,3]];

// Vertex bits select high X, Y and Z respectively. Each panel keeps the
// original winding. Reorient the source gear so the teeth face the viewer.
function box(mesh,lo,hi,rotation,band) {
  const c=Math.cos(rotation),s=Math.sin(rotation);
  const corners = Array.from({length:8},(_,i)=>{
    const [x,y,z] = lo.map((v,k)=>((i>>k&1)?hi[k]:v)-8);
    return [x*c+z*s,z*c-x*s,-y].map((v,k)=>center[k]+scale*v);
  });
  for(const face of panels) {
    const [a,b,c,d] = face.map(i=>corners[i]);
    const normal=unit(cross(subtract(b,a),subtract(d,a)));
    const index=mesh.normals.push(normal)-1;
    const start=mesh.positions.length;
    const row=n+1;
    for(let y=0;y<=n;y++) for(let x=0;x<=n;x++) {
      const u=x/n,v=y/n;
      mesh.positions.push(mix3(mix3(a,b,u),mix3(d,c,u),v).map(round));
      mesh.uvs.push([round((band*8+0.5+7*u)/32),round(1-(0.5+7*v)/8)]);
    }
    for(let y=0;y<n;y++) for(let x=0;x<n;x++) {
      const k=start+y*row+x;
      mesh.polys.push([k,k+1,k+1+row,k+row].map(i=>[i,index,i]));
    }
  }
}
const mesh=()=>({normalized_uvs:true,positions:[],normals:[],uvs:[],polys:[]});
const rim=mesh(),plate=mesh(),axle=mesh();
for (const angle of [0,-Math.PI/4]) {
  box(rim,[12,6.5,6.5],[17,9.5,9.5],angle,0);
  box(rim,[-1,6.5,6.5],[4,9.5,9.5],angle,0);
  box(rim,[6.5,6.5,12],[9.5,9.5,17],angle,0);
  box(rim,[6.5,6.5,-1],[9.5,9.5,4],angle,0);
}
box(plate,[2,6.55,2],[14,9.45,14],0,1);
box(plate,[4,6,4],[12,10,12],0,2);
box(axle,[6,0,6],[10,16,10],0,3);

const counts=[rim,plate,axle].map(m=>m.polys.length*4);
assert.deepEqual(counts,[192,48,24].map(v=>v*n*n));
const total = counts.reduce((a,b)=>a+b);
for(const m of [rim,plate,axle]){
  assert.equal(m.positions.length,m.uvs.length);
  for(const face of m.polys) {
    assert.equal(face.length,4);
    for(const [v,k,t] of face) {
      assert.ok(m.positions[v] && m.normals[k] && m.uvs[t]);
      assert.ok(m.uvs[t].every(x=> x>0 && x<1));
    }
    const [a,b,c]=face.map(([v])=>m.positions[v]);
    const normal=cross(subtract(b,a),subtract(c,a));
    const expect=m.normals[face[0][1]];
    assert.ok(normal.reduce((s,q,i)=>s+q*expect[i],0)>0);
  }
}
const geometry = {
  format_version:'1.12.0',
  'minecraft:geometry':[{
    description:{identifier:'geometry.fwprobe_gear',texture_width:32,texture_height:8,
      visible_bounds_width:3,visible_bounds_height:3,visible_bounds_offset:[0,0.25,0]},
    bones:[
      {name:'root',pivot:center,rotation:[12,-22,0]},
      {name:'rim',parent:'root',pivot:center,poly_mesh:rim},
      {name:'plate',parent:'root',pivot:[0,4,0.5],poly_mesh:plate},
      {name:'axle',parent:'root',pivot:[0,4,1],poly_mesh:axle},
      {name:'camera',pivot:[1,5,17]},
      {name:'idle_view',pivot:[1,5,17]},
      {name:'iron_view',pivot:[1,5,17]},
      {name:'positioning',pivot:[0,0,0]},
      {name:'thirdperson_hand',parent:'positioning',pivot:[0,1,0]},
      {name:'fixed',parent:'positioning',pivot:center},
      {name:'ground',parent:'positioning',pivot:[0,-1.625,0]}
    ]
  }]
};

// An original four-swatch test texture works without a resource pack or atlas.
const u32 = v=>{const b=Buffer.alloc(4); b.writeUInt32BE(v); return b;};
const concat = (...parts)=>Buffer.concat(parts);
function chunk(name,body){
  const data=concat(Buffer.from(name),body);
  return concat(u32(body.length),data,u32(crc32(data)));
}
function palette() {
  const swatches=[[239,148,55],[157,68,31],[47,148,166],[255,212,102]];
  const rows=[];
  for(let y=0;y<8;y++){
    const row=[0];
    for(let x=0;x<32;x++){
      const i=x%8;
      const mul=i===0||y===0?1.16:i===7||y===7?0.55:i===1||y===1?1.08:i===6||y===6?0.78:1;
      row.push(...swatches[x>>3].map(v=>Math.min(255,Math.round(v*mul))),255);
    }
    rows.push(Buffer.from(row));
  }
  return concat(Buffer.from([137,80,78,71,13,10,26,10]),
      chunk('IHDR',concat(u32(32),u32(8),Buffer.from([8,6,0,0,0]))),
      chunk('IDAT',deflateSync(concat(...rows))),chunk('IEND',Buffer.alloc(0)));
}
function save(path,bytes){
  const dest=join(out,path);
  mkdirSync(dirname(dest),{recursive:true});
  writeFileSync(dest,bytes);
}
const json=(path,value,pretty=false)=>save(path,JSON.stringify(value,null,pretty?2:0)+'\n');
save('FWPROBE.txt',marker+'\nS0 tiles per edge = '+n+'\nTML mesh bones = 3\nQUADS vertices = '+counts.join(' + ')+' = '+total+'\n');
save('LICENSE.txt',notice);
json('gunpack.meta.json',{namespace:'fwprobe'},true);
json('assets/fwprobe/gunpack_info.json',{version:'1.0.0',name:'Flywheel gear probe',desc:'Development rendering test',license:'MIT',authors:['Flywheel testModelMod contributors'],date:'2026-12-17'},true);
json('assets/fwprobe/lang/en_us.json',{'fwprobe.gear.name':'GPU test gear'},true);
json('assets/fwprobe/lang/zh_cn.json',{'fwprobe.gear.name':'GPU 测试齿轮'},true);
// The existing common-data object satisfies TaCZ's index validation. Only
// the custom visual model and its texture are provided by this fixture.
json('data/fwprobe/index/guns/gear.json',{name:'fwprobe.gear.name',type:'other',display:'fwprobe:gear',data:'tacz:glock_17_data',sort:1000},true);
json('assets/fwprobe/display/guns/gear.json',{
  model_type:'mesh',model:'fwprobe:gear',texture:'fwprobe:gear',hud:'fwprobe:gear',slot:'fwprobe:gear',
  transform:{scale:{thirdperson:[0.8,0.8,0.8],ground:[0.65,0.65,0.65],fixed:[1,1,1]}}
},true);
json('assets/fwprobe/geo_models/gear.json',geometry);
save('assets/fwprobe/textures/gear.png',palette());
console.log('fwprobe:gear',JSON.stringify({out,n,counts,total}));
