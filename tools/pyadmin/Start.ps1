param([switch]$Domain,[switch]$Init)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$env:PASS_HOST=if($Domain){'pass.fuzstar.com'}else{'localhost:3009'}
New-Item -ItemType Directory -Force private|Out-Null
$cp='target/classes;target/dependency/*'
if($Init){
 & java -cp $cp com.fuzstar.pass.Bootstrap
 exit $LASTEXITCODE
}
if(!(Test-Path private/tls.p12)){
 [IO.File]::WriteAllText((Join-Path $PSScriptRoot 'private/tls.pass'),[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)))
 keytool -genkeypair -alias local -keyalg EC -groupname secp256r1 -keystore private/tls.p12 -storetype PKCS12 -storepass:file private/tls.pass -validity 90 -dname 'CN=localhost' -ext 'SAN=dns:localhost,ip:127.0.0.1,ip:10.0.2.2'
 if($LASTEXITCODE){throw '无法生成本地测试证书'}
 keytool -exportcert -alias local -keystore private/tls.p12 -storepass:file private/tls.pass -rfc -file private/localhost.pem
 if($LASTEXITCODE){throw '无法导出测试公钥证书'}
}
java -cp $cp com.fuzstar.pass.Server
