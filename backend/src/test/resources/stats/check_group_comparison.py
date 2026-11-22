"""组间比较的期望值。只用 Python 标准库，按教科书公式独立计算；p 值用 Simpson 数值积分，分位数用二分。"""
import math

def mean(x): return sum(x)/len(x)
def var(x):
    m=mean(x); return sum((v-m)**2 for v in x)/(len(x)-1)

def simpson(f,a,b,n=200000):
    if b<=a: return 0.0
    h=(b-a)/n; s=f(a)+f(b)
    for i in range(1,n): s+=(4 if i%2 else 2)*f(a+i*h)
    return s*h/3

def t_pdf(x,nu):
    c=math.exp(math.lgamma((nu+1)/2)-math.lgamma(nu/2))/math.sqrt(nu*math.pi)
    return c*(1+x*x/nu)**(-(nu+1)/2)

def t_two_sided(t,nu):
    return 1-2*simpson(lambda x:t_pdf(x,nu),0,abs(t))

def t_quantile(p,nu):
    lo,hi=0.0,50.0
    for _ in range(200):
        mid=(lo+hi)/2
        if 0.5+simpson(lambda x:t_pdf(x,nu),0,mid,20000)<p: lo=mid
        else: hi=mid
    return (lo+hi)/2

def f_pdf(x,d1,d2):
    if x<=0: return 0.0
    lb=math.lgamma(d1/2)+math.lgamma(d2/2)-math.lgamma((d1+d2)/2)
    return math.exp((d1/2)*math.log(d1/d2)+(d1/2-1)*math.log(x)-((d1+d2)/2)*math.log(1+d1*x/d2)-lb)

def f_upper(f,d1,d2):
    # 代换 x = u^2，消掉 df1 小时 0 点附近的奇点
    return 1-simpson(lambda u: f_pdf(u*u,d1,d2)*2*u if u>0 else 0.0,0,math.sqrt(f))

def welch(a,b):
    d=mean(b)-mean(a); va=var(a)/len(a); vb=var(b)/len(b); se=math.sqrt(va+vb)
    df=(va+vb)**2/(va**2/(len(a)-1)+vb**2/(len(b)-1)); t=d/se
    q=t_quantile(0.975,df)
    return dict(diff=d,t=t,df=df,p=t_two_sided(t,df),lo=d-q*se,hi=d+q*se)

def cohen(a,b):
    sp=math.sqrt(((len(a)-1)*var(a)+(len(b)-1)*var(b))/(len(a)+len(b)-2)); return (mean(b)-mean(a))/sp

def welch_anova(gs):
    k=len(gs); w=[len(g)/var(g) for g in gs]; W=sum(w); m=[mean(g) for g in gs]
    c=sum(wi*mi for wi,mi in zip(w,m))/W
    A=sum(wi*(mi-c)**2 for wi,mi in zip(w,m))/(k-1)
    lam=sum((1-wi/W)**2/(len(g)-1) for wi,g in zip(w,gs))
    B=1+2*(k-2)/(k*k-1)*lam; F=A/B; d2=(k*k-1)/(3*lam)
    return dict(F=F,df1=k-1,df2=d2,p=f_upper(F,k-1,d2))

def classic_anova(gs):
    allv=[v for g in gs for v in g]; gm=mean(allv); k=len(gs); N=len(allv)
    ssb=sum(len(g)*(mean(g)-gm)**2 for g in gs); ssw=sum(sum((v-mean(g))**2 for v in g) for g in gs)
    F=(ssb/(k-1))/(ssw/(N-k)); return dict(F=F,df1=k-1,df2=N-k,p=f_upper(F,k-1,N-k))

def eta2(gs):
    allv=[v for g in gs for v in g]; gm=mean(allv)
    return sum(len(g)*(mean(g)-gm)**2 for g in gs)/sum((v-gm)**2 for v in allv)

def holm(ps):
    order=sorted(range(len(ps)),key=lambda i:ps[i]); m=len(ps); out=[0]*m; run=0
    for r,i in enumerate(order):
        run=max(run,min(1,(m-r)*ps[i])); out[i]=run
    return out

def ci_mean(x):
    q=t_quantile(0.975,len(x)-1); h=q*math.sqrt(var(x)/len(x)); return mean(x)-h,mean(x)+h

sleep1=[0.7,-1.6,-0.2,-1.2,-0.1,3.4,3.7,0.8,0.0,2.0]
sleep2=[1.9,0.8,1.1,0.1,-0.1,4.4,5.5,1.6,4.6,3.4]
print('sleep welch', welch(sleep1,sleep2)); print('sleep d', cohen(sleep1,sleep2))
print('sleep ci1', ci_mean(sleep1), 'ci2', ci_mean(sleep2))
print('sleep sd', math.sqrt(var(sleep1)), math.sqrt(var(sleep2)))
print('sleep welch anova', welch_anova([sleep1,sleep2]))

a=[2,3,3,4,5,3,4]; b=[4,5,4,6,5,5,6,4]; c=[3,4,6,7,5,6,8,7,6]
print('three welch anova', welch_anova([a,b,c]))
print('three classic', classic_anova([a,b,c]))
print('three eta2', eta2([a,b,c]))
pairs=[(a,b),(a,c),(b,c)]
ws=[welch(x,y) for x,y in pairs]
for w in ws: print('pair', w)
print('holm', holm([w['p'] for w in ws]))
print('contrast a->c', welch(a,c))
print('means', mean(a),mean(b),mean(c), 'sd', [math.sqrt(var(g)) for g in (a,b,c)])
print('ci a', ci_mean(a))

z=[4,4,4,4]; y=[2,3,4,3,2]; x=[5,6,5,7,6]
print('zero classic', classic_anova([z,y,x]), 'eta2', eta2([z,y,x]))
print('holm example', holm([0.01,0.04,0.03,0.005]))
