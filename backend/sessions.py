"""Single-pair sessions: long random login codes, expiring hashed bearer sessions."""
import hashlib
import hmac
import secrets
from datetime import timedelta
from fastapi import Header, Depends, Response

SCHEMA = '''
CREATE TABLE IF NOT EXISTS auth_sessions(
    role TEXT PRIMARY KEY CHECK(role IN ('admin','player')),
    token_hash TEXT NOT NULL UNIQUE,
    expires INTEGER NOT NULL,
    login_hash TEXT NOT NULL
);
'''
TTL = timedelta(hours=24)

def digest(value):
    return hashlib.sha256(value.encode()).hexdigest()


def register(app, tx, fail, now, hashes, allow_legacy=False):
    def bearer(authorization):
        if not authorization.startswith('Bearer ') or len(authorization)>512:
            fail(401,'authentication required')
        return authorization[7:]

    def code_role(value):
        h=digest(value)
        return next((r for r,v in hashes.items() if hmac.compare_digest(h,v)),None)

    def auth(authorization:str=Header(default='')):
        value=bearer(authorization)
        if allow_legacy:
            role=code_role(value)
            if role: return role
        with tx() as c:
            row=c.execute('SELECT role,login_hash FROM auth_sessions WHERE token_hash=? AND expires>?',
                          (digest(value),int(now().timestamp()))).fetchone()
            if not row or not hmac.compare_digest(row['login_hash'],hashes[row['role']]): fail(401,'session invalid or expired')
            return row['role']

    @app.post('/auth/login')
    def login(response:Response,authorization:str=Header(default='')):
        role=code_role(bearer(authorization))
        if not role: fail(401,'invalid login code')
        token='wp_'+secrets.token_urlsafe(32)
        expires=int((now()+TTL).timestamp())
        with tx() as c:
            c.execute('INSERT INTO auth_sessions VALUES(?,?,?,?) ON CONFLICT(role) DO UPDATE SET token_hash=excluded.token_hash,expires=excluded.expires,login_hash=excluded.login_hash',
                      (role,digest(token),expires,hashes[role]))
        response.headers['Cache-Control']='no-store'
        return {'role':role,'token':token,'expires_at':expires}

    @app.get('/auth/me')
    def me(role=Depends(auth)):
        return {'role':role}

    @app.post('/auth/logout')
    def logout(authorization:str=Header(default='')):
        value=bearer(authorization)
        with tx() as c:
            c.execute('DELETE FROM auth_sessions WHERE token_hash=?',(digest(value),))
        return {'logged_out':True}

    return auth
