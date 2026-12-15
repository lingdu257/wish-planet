"""Explicit random recommendations and one-shot visible administrator selections.

These are choices, not monetary lottery results. Taking a recommendation never
spends currency, modifies a match, grants an award or imposes a challenge.
"""
import secrets
from typing import Literal
from fastapi import Depends, Header
from pydantic import BaseModel, Field

KINDS=('gift','contract','card','vault','challenge')
SCHEMA='''
CREATE TABLE IF NOT EXISTS wheel_presets(
    kind TEXT PRIMARY KEY, value TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS wheel_recommendations(
    kind TEXT PRIMARY KEY, value TEXT NOT NULL, label TEXT NOT NULL,
    mode TEXT NOT NULL CHECK(mode IN ('random','designated'))
);
'''
Kind=Literal['gift','contract','card','vault','challenge']


def register(app,rules,auth,permit,tx,once,fail):
    class Preset(BaseModel):
        kind:Kind
        value:str|None=Field(default=None,max_length=128)
    class Choice(BaseModel):
        kind:Kind
        mode:Literal['random','designated']='random'
        expected:str|None=Field(default=None,max_length=128)

    def options(c,kind):
        if kind=='gift':
            return [{'value':p['id'],'label':p['name']} for p in rules['prizes']]
        if kind=='contract':
            return [{'value':str(i+1),'label':f"契约 {i+1} · 淘汰{v['kills']}人 · 前{v['rank']}"} for i,v in enumerate(rules['contracts'])]
        if kind=='card':
            catalog={i:card['name'] for i,card in enumerate(rules['cards'],1)}
            catalog.update({i:card['name'] for i,card in enumerate(rules['rare_cards'],24) if card['availability']=='milestone_only'})
            return [{'value':r['id'],'label':catalog[r['code']]}
                    for r in c.execute("SELECT id,code FROM game_cards WHERE state='owned' ORDER BY rowid")
                    if r['code'] in catalog]
        if kind=='vault':
            return [{'value':r['id'],'label':r['title']} for r in c.execute("SELECT id,title FROM game_vault WHERE state='open' ORDER BY rowid")]
        return [{'value':str(i),'label':name} for i,name in enumerate(name for group in rules['penalties'] for name in group)]

    @app.get('/wheel/recommendations')
    def list_choices(role=Depends(auth)):
        with tx() as c:
            out=[]
            for kind in KINDS:
                opts=options(c,kind)
                preset=c.execute('SELECT value FROM wheel_presets WHERE kind=?',(kind,)).fetchone()
                latest=c.execute('SELECT value,label,mode FROM wheel_recommendations WHERE kind=?',(kind,)).fetchone()
                visible_preset=next((x for x in opts if preset and x['value']==preset['value']),None)
                out.append({'kind':kind,'options':opts,'preset':visible_preset,
                    'preset_invalid':bool(preset and visible_preset is None),
                    'latest':dict(latest) if latest else None})
            return {'categories':out}

    @app.post('/admin/wheel/preset')
    def set_preset(body:Preset,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'admin')
        def f(c):
            if body.value is None:
                c.execute('DELETE FROM wheel_presets WHERE kind=?',(body.kind,))
                return {'kind':body.kind,'preset':None}
            opt=next((x for x in options(c,body.kind) if x['value']==body.value),None)
            if not opt: fail(409,'recommendation unavailable')
            c.execute('INSERT INTO wheel_presets VALUES(?,?) ON CONFLICT(kind) DO UPDATE SET value=excluded.value',(body.kind,body.value))
            return {'kind':body.kind,'preset':opt}
        return once(role,key,{'op':'wheel_preset',**body.model_dump()},f)

    @app.post('/wheel/recommend')
    def recommend(body:Choice,key:str=Header(alias='Idempotency-Key'),role=Depends(auth)):
        permit(role,'player')
        def f(c):
            opts=options(c,body.kind)
            if not opts: fail(409,'no available options')
            if body.mode=='designated':
                p=c.execute('SELECT value FROM wheel_presets WHERE kind=?',(body.kind,)).fetchone()
                if not p or p['value']!=body.expected: fail(409,'specified recommendation changed')
                opt=next((x for x in opts if x['value']==body.expected),None)
                if not opt: fail(409,'specified recommendation unavailable')
            else:
                opt=secrets.choice(opts)
            c.execute('DELETE FROM wheel_presets WHERE kind=?',(body.kind,))
            c.execute('INSERT INTO wheel_recommendations VALUES(?,?,?,?) ON CONFLICT(kind) DO UPDATE SET value=excluded.value,label=excluded.label,mode=excluded.mode',
                      (body.kind,opt['value'],opt['label'],body.mode))
            return {'kind':body.kind,**opt,'mode':body.mode,'options':opts}
        return once(role,key,{'op':'wheel_recommend',**body.model_dump()},f)
