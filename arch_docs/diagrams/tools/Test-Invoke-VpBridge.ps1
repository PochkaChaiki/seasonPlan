param(
    [string]$VisualParadigm = 'X:\apps\Visual Paradigm CE 18.1',
    [string]$BaselineProject = (Join-Path $PSScriptRoot '..\SeasonPlan.vpp')
)
$ErrorActionPreference = 'Stop'
$bridge = Join-Path $PSScriptRoot 'Invoke-VpBridge.ps1'
$work = Join-Path $env:TEMP ('vp-bridge author''s test ' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
function Assert($condition, $message) { if (!$condition) { throw $message } }
function Invoke-Bridge($operation, $inputProject, $output, $spec, $focus, $expectedError) {
    $args = @('-NoProfile','-ExecutionPolicy','Bypass','-File',$bridge,
        '-Operation',$operation,'-InputProject',$inputProject,'-OutputDirectory',$output,'-VisualParadigm',$VisualParadigm)
    if ($spec) { $args += @('-Spec',$spec) }
    if ($focus) { $args += @('-FocusDiagram',$focus) }
    $ErrorActionPreference = 'Continue'
    $log = & powershell.exe @args 2>&1 | Out-String
    if ($expectedError) {
        Assert ($LASTEXITCODE -ne 0 -and $log.Contains($expectedError)) "Expected '$expectedError', received: $log"
    } else { Assert ($LASTEXITCODE -eq 0) "Bridge failed: $log" }
}
try {
    $input = Join-Path $work 'input project.vpp'
    Copy-Item -LiteralPath $BaselineProject -Destination $input
    $hash = (Get-FileHash -LiteralPath $input).Hash
    $occupied = Join-Path $work 'occupied'
    New-Item -ItemType Directory -Path $occupied | Out-Null
    $sentinel = Join-Path $occupied 'keep.txt'
    Set-Content -LiteralPath $sentinel -Value 'keep me'
    Invoke-Bridge Inspect $input $occupied $null $null 'Output already exists'
    Assert ((Get-Content -LiteralPath $sentinel) -eq 'keep me') 'Existing output changed'
    Invoke-Bridge Inspect $input $input $null $null 'Output already exists'

    $spec = Join-Path $work 'author edited.xml'
    $rejected = Join-Path $work 'rejected'
    Set-Content -LiteralPath $spec -Encoding UTF8 -Value '<!DOCTYPE project [<!ENTITY x SYSTEM "file:///should-not-be-read">]><project name="&x;"/>'
    Invoke-Bridge Generate $input $rejected $spec $null 'DOCTYPE'
    Assert (!(Test-Path -LiteralPath $rejected)) 'Unsafe XML published output'
    Set-Content -LiteralPath $spec -Encoding UTF8 -Value '<invalid/>'
    Invoke-Bridge Generate $input $rejected $spec $null 'Expected <project>'
    Assert (!(Test-Path -LiteralPath $rejected)) 'Invalid XML published output'
    Set-Content -LiteralPath $spec -Encoding UTF8 -Value '<project name="Test"><diagram id="../escape" name="Contract test view" kind="package"/></project>'
    Invoke-Bridge Generate $input $rejected $spec $null 'Invalid diagram id'
    Assert (!(Test-Path -LiteralPath $rejected)) 'Invalid ID published output'

    Set-Content -LiteralPath $spec -Encoding UTF8 -Value @'
<project name="Bridge test"><package id="demo" name="Demo"/>
<diagram id="demo-packages" name="Contract test view" kind="package" width="850" height="720" notes="Test notes">
<node id="demo" x="150" y="160" w="300" h="100"/>
</diagram></project>
'@
    $generated = Join-Path $work 'generated output'
    Invoke-Bridge Generate $input $generated $spec $null $null
    $generatedProject = Join-Path $generated 'SeasonPlan.vpp'
    $generatedHash = (Get-FileHash -LiteralPath $generatedProject).Hash
    $receipt = Get-Content -LiteralPath (Join-Path $generated 'receipt.json') -Raw | ConvertFrom-Json
    Assert ($receipt.outputSha256 -eq $generatedHash -and $receipt.inputSha256 -eq $hash) 'Generation receipt hash mismatch'
    $inspected = Join-Path $work 'inspection output'
    Invoke-Bridge Inspect $generatedProject $inspected $null 'Contract test view' $null
    [xml]$inventory = Get-Content -LiteralPath (Join-Path $inspected 'inventory.xml') -Raw -Encoding UTF8
    $diagrams = @($inventory.SelectNodes('/native-project/diagram'))
    Assert ($diagrams.Count -eq 1 -and $diagrams[0].name -eq 'Contract test view' -and $diagrams[0].id) 'Wrong native inventory'
    Assert ((Get-Item -LiteralPath (Join-Path $inspected 'focus.svg')).Length -gt 100) 'No focused SVG'
    Assert ((Get-Item -LiteralPath (Join-Path $inspected 'focus.png')).Length -gt 100) 'No focused PNG'
    Assert ((Get-FileHash -LiteralPath $generatedProject).Hash -eq $generatedHash) 'Inspect altered its input'

    Set-Content -LiteralPath $spec -Encoding UTF8 -Value @'
<deployment id="test-deployment" name="Contract deployment">
<element id="device" type="Node" stereotype="device" name="Host" x="50" y="50" w="500" h="250"/>
<element id="release" parent="device" type="Artifact" name="demo.jar" x="70" y="140" w="260" h="75"/>
<element id="notes" type="NOTE" name="Contract deployment note" x="50" y="350" w="500" h="80"/>
</deployment>
'@
    $appended = Join-Path $work 'appended output'
    Invoke-Bridge AppendDeployment $generatedProject $appended $spec $null $null
    [xml]$extended = Get-Content -LiteralPath (Join-Path $appended 'inventory.xml') -Raw -Encoding UTF8
    $carried = $extended.SelectSingleNode('/native-project/diagram[@name="Contract test view"]')
    Assert ($carried.id -eq $diagrams[0].id) 'Append changed carried diagram ID'
    Assert ($extended.SelectSingleNode('/native-project/diagram[@type="DeploymentDiagram" and @name="Contract deployment"]')) 'No native deployment diagram'
    Assert ($extended.SelectSingleNode('/native-project/focus/deployment')) 'Nested Artifact has no native Deployment'
    Assert ($extended.SelectSingleNode('/native-project/focus/shape[@type="NOTE" and @documentation="Contract deployment note"]')) 'No native note documentation'
    Assert (@(Get-ChildItem -LiteralPath $appended -Force | Where-Object Name -like '*.bak*').Count -eq 0) 'Scratch backup was published'
    $appendedProject = Join-Path $appended 'SeasonPlan-with-deployment.vpp'
    $appendedHash = (Get-FileHash -LiteralPath $appendedProject).Hash
    Invoke-Bridge AppendDeployment $appendedProject $rejected $spec $null 'already exists'
    Assert (!(Test-Path -LiteralPath $rejected)) 'Duplicate deployment published output'
    Assert ((Get-FileHash -LiteralPath $appendedProject).Hash -eq $appendedHash) 'Duplicate append altered input'
    Assert ((Get-FileHash -LiteralPath $generatedProject).Hash -eq $generatedHash) 'Append altered its input'
    Assert ((Get-FileHash -LiteralPath $input).Hash -eq $hash) 'Bridge altered its baseline'
    'PASS: overwrite refusal, XML rejection, staged publish, generate, inspect, append and input hashes'
} finally { Remove-Item -LiteralPath $work -Recurse -Force }
