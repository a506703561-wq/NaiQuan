// node tests/FightPromptTest.mjs
import assert from 'node:assert/strict'
import { fightPrompt } from '../ui/hud.js'

const base={phase:'FIGHT', follow:'NONE', drill:'FREE', aim:'', keys:''}
const prompt=overrides=>fightPrompt({...base,...overrides})
const cue=overrides=>prompt(overrides)[4]

for(const left of [true,false]){
  for(const move of ['HOOK','UPPER']){
    const p=cue({nextPunch:move,nextLeft:left,comboAim:'BELLY'})
    assert.equal(p.hand,left?'L':'R')
    assert.equal(p.swipe,move==='UPPER'?'up':left?'right':'left')
    assert.equal(p.target,null)
    assert.equal(p.suggested,null)
    assert.equal(p.limit,0)
  }
}
const free=cue({teaching:true,lesson:0})
assert.ok(free.either && free.suggested==='CHEST' && !free.target)
assert.equal(cue({nextPunch:'JAB',comboAim:'BELLY'}).suggested,'BELLY')
assert.equal(cue({nextPunch:'JAB',aim:'HEAD',holdR:.05}).stage,'release')
const ring={qte:.4,readRing:'HIT',readPart:'HEAD',aim:'BELLY'}
assert.equal(cue(ring).target,'HEAD')
assert.equal(cue({...ring,holdL:.08}).stage,'aim')
assert.equal(cue({...ring,holdL:.08,aim:'HEAD'}).stage,'release')
const combo={follow:'SEQUENCE',followReady:true,nextPunch:'CROSS',nextLeft:false}
assert.equal(cue(combo).hand,'R')
assert.equal(cue({...combo,holdL:.1}).stage,'cancel')

const surge={kind:'ORBIT',title:'虚式·茈',releaseAge:1,beats:10,successes:4,index:5}
const boss=(overrides,keys='')=>prompt({surge:{...surge,...overrides},keys})[1]
assert.equal(boss({releaseAge:-.8,guardSide:-1}),'只按住 Q 左防')
assert.equal(boss({prompt:'BLOCK_RIGHT'},'Q'),'松开 Q，只按住 E')
assert.equal(boss({prompt:'BLOCK_BOTH'}),'同时按住 Q + E')
assert.equal(boss({prompt:'BLOCK_LEFT',settling:true}),'防住 4 / 10')
console.log('Fight prompts OK · swipes, straight targets, chain, guard changes and score')
