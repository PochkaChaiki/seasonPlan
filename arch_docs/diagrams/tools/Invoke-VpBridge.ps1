[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Generate','Inspect','AppendDeployment')][string]$Operation,
    [Parameter(Mandatory)][string]$InputProject,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [string]$Spec,
    [string]$FocusDiagram,
    [string]$VisualParadigm = 'X:\apps\Visual Paradigm CE 18.1'
)
$ErrorActionPreference = 'Stop'
$source = Get-Item -LiteralPath $InputProject
if ($source.PSIsContainer -or $source.Extension -ne '.vpp') { throw 'InputProject must be a saved .vpp file' }
$out = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
if (Test-Path -LiteralPath $out) { throw "Output already exists: $out. Choose a new directory." }
$parent = [IO.Path]::GetDirectoryName($out)
if (!(Test-Path -LiteralPath $parent -PathType Container)) { throw "Output parent must already exist: $parent" }
if ([bool]$Spec -ne ($Operation -ne 'Inspect')) { throw 'Specify -Spec only for Generate or AppendDeployment' }
if ($FocusDiagram -and $Operation -ne 'Inspect') { throw '-FocusDiagram is only for Inspect; AppendDeployment verifies and exports the new diagram' }
if ($Spec) { $specSource = Get-Item -LiteralPath $Spec; if ($specSource.PSIsContainer) { throw 'Spec must be an XML file' } }
$vp = (Get-Item -LiteralPath $VisualParadigm).FullName
$id = [Guid]::NewGuid().ToString('N')
$work = Join-Path $parent ('.vp-bridge-' + $id)
$stage = Join-Path $work 'publish'
$pluginId = 'seasonplan.bridge.' + $id
$plugin = Join-Path $env:APPDATA ('VisualParadigm\plugins\' + $pluginId)
$utf8 = New-Object Text.UTF8Encoding($false)

function Hash-File($path) { (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant() }
function Invoke-Native($mode, $project, $argument, $destination) {
    Push-Location (Join-Path $vp 'bin')
    try {
        $ErrorActionPreference = 'Continue' # VP writes benign diagnostics to stderr.
        $log = Join-Path $work ($mode + '.log')
        # VP reparses -pluginargs on spaces and quotes. Use one token; file paths stay intact.
        $token = [Convert]::ToBase64String($utf8.GetBytes("$mode|$argument|$destination"))
        & "$vp\jre\bin\java.exe" '-Djava.awt.headless=true' '-Xmx4096m' -cp '.;..\lib\*;..\ormlib\*' `
            com.vp.cmd.Plugin -project $project -pluginid $pluginId -pluginargs $token *> $log
        $exitCode = $LASTEXITCODE
    } finally { Pop-Location }
    $failure = Join-Path $destination 'failure.txt'
    $success = Join-Path $destination ($mode + '-success.txt')
    if (Test-Path -LiteralPath $failure) { throw "VP $mode failed: $(Get-Content -LiteralPath $failure -Raw -Encoding UTF8)" }
    if ($exitCode -ne 0 -or !(Test-Path -LiteralPath $success)) {
        throw "VP $mode failed (exit $exitCode or missing success marker): $((Get-Content -LiteralPath $log -Tail 25) -join "`n")"
    }
    Remove-Item -LiteralPath $success
}
function Read-Inventory($path) {
    # Native-generated XML is machine-readable UTF-8. SelectNodes also handles one or zero rows.
    [xml]$doc = Get-Content -Raw -Encoding UTF8 -LiteralPath $path
    $doc.SelectNodes('/native-project/diagram')
}
function Require-Preview($destination) {
    foreach ($name in 'focus.svg','focus.png') {
        if ((Get-Item -LiteralPath (Join-Path $destination $name)).Length -le 100) { throw "VP did not export a usable $name" }
    }
}
function Copy-Snapshot($file, $destination, $expectedHash) {
    Copy-Item -LiteralPath $file -Destination $destination
    if ((Hash-File $destination) -ne $expectedHash) { throw "File changed during copy: $file" }
}

New-Item -ItemType Directory -Path $work | Out-Null
try {
    New-Item -ItemType Directory -Path $stage,$plugin | Out-Null
    $inputHash = Hash-File $source.FullName
    $scratch = Join-Path $work 'input.vpp'
    Copy-Snapshot $source.FullName $scratch $inputHash
    $specHash = $null
    $specCopy = ''
    if ($Spec) {
        $specHash = Hash-File $specSource.FullName
        $specCopy = Join-Path $work 'spec.xml'
        Copy-Snapshot $specSource.FullName $specCopy $specHash
    }
    $baseCount = $null; $outputHash = $null; $outputName = $null
    & javac --release 11 -encoding UTF-8 -cp "$vp\lib\openapi.jar" -d $plugin `
        (Join-Path $PSScriptRoot 'SeasonPlanDiagramPlugin.java') (Join-Path $PSScriptRoot 'SeasonPlanBridgePlugin.java')
    if ($LASTEXITCODE -ne 0) { throw 'Native bridge compilation failed' }
    $descriptor = '<plugin id="' + $pluginId + '" name="SeasonPlan CLI bridge" version="1.0" provider-name="SeasonPlan" class="SeasonPlanBridgePlugin"><runtime><library path="."/></runtime></plugin>'
    [IO.File]::WriteAllText((Join-Path $plugin 'plugin.xml'),$descriptor,$utf8)
    if ($Operation -eq 'Inspect') {
        $focusFile = ''
        if ($FocusDiagram) {
            $focusFile = Join-Path $work 'focus.txt'
            [IO.File]::WriteAllText($focusFile,$FocusDiagram,$utf8)
        }
        Invoke-Native 'inventory' $scratch $focusFile $stage
        if ($FocusDiagram) { Require-Preview $stage }
    } else {
        $author = Join-Path $work 'author'
        New-Item -ItemType Directory -Path $author | Out-Null
        if ($Operation -eq 'Generate') {
            Invoke-Native 'generate' $scratch $specCopy $author
            $outputName = 'SeasonPlan.vpp'
            $verify = 'verify-generate'
        } else {
            # Keep the comparison separate from the copy opened for authoring.
            $baseline = Join-Path $work 'baseline.vpp'
            Copy-Snapshot $source.FullName $baseline $inputHash
            Invoke-Native 'inventory' $baseline '' $stage
            $before = Join-Path $stage 'baseline-inventory.xml'
            Move-Item -LiteralPath (Join-Path $stage 'inventory.xml') -Destination $before
            Invoke-Native 'append-deployment' $scratch $specCopy $author
            $outputName = 'SeasonPlan-with-deployment.vpp'
            $verify = 'verify-deployment'
        }
        $candidate = Join-Path $author $outputName
        $outputHash = Hash-File $candidate
        $reopen = Join-Path $work 'reopen.vpp'
        Copy-Snapshot $candidate $reopen $outputHash
        Invoke-Native $verify $reopen $specCopy $stage
        if ($Operation -eq 'AppendDeployment') {
            $original = @(Read-Inventory $before)
            $baseCount = $original.Count
            $rows = @(Read-Inventory (Join-Path $stage 'inventory.xml'))
            $after = @{}
            foreach ($row in $rows) { $after[$row.id] = $row.OuterXml }
            foreach ($row in $original) {
                if ($after[$row.id] -cne $row.OuterXml) { throw "Carried diagram inventory changed: $($row.name)" }
            }
            if ($after.Count -ne ($baseCount + 1)) { throw 'Append did not add exactly one diagram' }
            Require-Preview $stage
        }
        Move-Item -LiteralPath $candidate -Destination (Join-Path $stage $outputName)
    }
    $nativeCount = @(Read-Inventory (Join-Path $stage 'inventory.xml')).Count
    if ((Hash-File $source.FullName) -ne $inputHash) { throw 'Input project changed before publication' }
    if ($Spec -and (Hash-File $specSource.FullName) -ne $specHash) { throw 'Author spec changed before publication' }
    $receipt = [ordered]@{
        operation = $Operation; inputSha256 = $inputHash; specSha256 = $specHash
        outputProject = $outputName; outputSha256 = $outputHash; diagrams = $nativeCount
        baselineDiagrams = $baseCount; reopenedInSeparateProcess = ($Operation -ne 'Inspect')
        carriedInventoryCompared = ($Operation -eq 'AppendDeployment')
    }
    [IO.File]::WriteAllText((Join-Path $stage 'receipt.json'),($receipt | ConvertTo-Json),$utf8)
    # Stage and destination share a volume. Directory.Move fails if the destination now exists.
    [IO.Directory]::Move($stage,$out)
    Get-Content -LiteralPath (Join-Path $out 'receipt.json') -Raw -Encoding UTF8
} finally {
    Remove-Item -LiteralPath $plugin,$work -Recurse -Force -ErrorAction SilentlyContinue
}
