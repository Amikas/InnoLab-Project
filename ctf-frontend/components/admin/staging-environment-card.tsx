"use client"

import { useCallback, useEffect, useRef, useState } from "react"
import { ExternalLink, Loader2, Power, RotateCcw } from "lucide-react"
import { useTranslation } from "react-i18next"
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card"
import {
  finishStagingEnvironment,
  getStagingStatus,
  startStagingEnvironment,
  type AdminStagingStatus,
  type StagingState,
} from "@/lib/api/admin"

const DEFAULT_STAGING_URL =
  "http://inno1-bif3-p1-w25.cs.technikum-wien.at:57777"
const POLL_INTERVAL_MS = 5000
const STATUS_REFRESH_MS = 15000

const BADGE_VARIANT: Record<
  StagingState,
  "default" | "secondary" | "outline" | "destructive"
> = {
  disabled: "outline",
  stopped: "secondary",
  starting: "outline",
  running: "default",
  stopping: "outline",
  error: "destructive",
}

function isHttpUrl(value: string | undefined): boolean {
  if (!value) return false
  try {
    const url = new URL(value)
    return (
      (url.protocol === "http:" || url.protocol === "https:") &&
      !url.username &&
      !url.password
    )
  } catch {
    return false
  }
}

function stagingUrl(status: AdminStagingStatus): string {
  return isHttpUrl(status.url) && status.url
    ? status.url.replace(/\/+$/, "")
    : DEFAULT_STAGING_URL
}

function formatExpiry(value: string): string | null {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return null
  return date.toLocaleString(undefined, {
    dateStyle: "medium",
    timeStyle: "short",
  })
}

export default function StagingEnvironmentCard() {
  const { t } = useTranslation()
  const [status, setStatus] = useState<AdminStagingStatus | null>(null)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState<"start" | "finish" | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [confirmOpen, setConfirmOpen] = useState(false)
  const statusRequest = useRef(0)
  const tRef = useRef(t)
  tRef.current = t

  const loadStatus = useCallback(
    async (showSpinner: boolean, clearError = true) => {
      const request = ++statusRequest.current
      if (showSpinner) setLoading(true)
      try {
        const next = await getStagingStatus()
        if (request !== statusRequest.current) return
        setStatus(next)
        if (clearError) setError(null)
      } catch (err) {
        if (request !== statusRequest.current) return
        setError(
          err instanceof Error
            ? err.message
            : tRef.current("admin.staging.loadFailed")
        )
      } finally {
        if (showSpinner && request === statusRequest.current) setLoading(false)
      }
    },
    []
  )

  useEffect(() => {
    void loadStatus(true)
  }, [loadStatus])

  const state = status?.state

  useEffect(() => {
    if (!state || state === "disabled" || busy || loading) return
    const intervalMs =
      state === "starting" || state === "stopping" ? POLL_INTERVAL_MS : STATUS_REFRESH_MS
    const interval = setInterval(() => {
      void loadStatus(false)
    }, intervalMs)
    return () => clearInterval(interval)
  }, [state, busy, loading, loadStatus])

  async function run(action: "start" | "finish") {
    // An earlier poll must not overwrite the state returned by the action.
    statusRequest.current++
    setBusy(action)
    setError(null)
    try {
      const next =
        action === "start"
          ? await startStagingEnvironment()
          : await finishStagingEnvironment()
      setStatus(next)
    } catch (err) {
      setError(
        err instanceof Error ? err.message : t("admin.staging.actionFailed")
      )
      void loadStatus(false, false)
    } finally {
      setBusy(null)
    }
  }

  const transitional = state === "starting" || state === "stopping"
  const expiry = status?.expiresAt ? formatExpiry(status.expiresAt) : null
  const release = status?.release?.slice(0, 7)

  return (
    <Card className="mb-8">
      <CardHeader className="pb-0">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <CardTitle className="text-lg">
              {t("admin.staging.title")}
            </CardTitle>
            <CardDescription>{t("admin.staging.description")}</CardDescription>
          </div>
          {status ? (
            <Badge variant={BADGE_VARIANT[status.state]}>
              {t(`admin.staging.state.${status.state}`)}
            </Badge>
          ) : (
            <Badge variant="outline">{t("admin.staging.loading")}</Badge>
          )}
        </div>
      </CardHeader>
      <CardContent className="space-y-4">
        {error ? (
          <p className="text-sm text-destructive" role="alert">
            {error}
          </p>
        ) : null}

        {loading && !status ? (
          <p
            className="flex items-center gap-2 text-sm text-muted-foreground"
            role="status"
          >
            <Loader2 className="h-4 w-4 animate-spin" />
            {t("admin.staging.loading")}
          </p>
        ) : null}

        {status && !loading ? (
          <>
            {expiry || release ? (
              <p className="text-sm text-muted-foreground">
                {expiry
                  ? t("admin.staging.expires", { time: expiry })
                  : null}
                {release ? (
                  <span className="ml-2 text-xs">
                    {t("admin.staging.release", { release })}
                  </span>
                ) : null}
              </p>
            ) : null}

            <div className="flex flex-wrap items-center gap-2">
              {state === "running" ? (
                <>
                  <Button asChild>
                    <a
                      href={stagingUrl(status)}
                      target="_blank"
                      rel="noopener noreferrer"
                    >
                      <ExternalLink className="h-4 w-4" />
                      {t("admin.staging.open")}
                    </a>
                  </Button>
                  <Button
                    variant="secondary"
                    onClick={() => setConfirmOpen(true)}
                    disabled={busy !== null}
                  >
                    {busy === "finish" ? (
                      <Loader2 className="h-4 w-4 animate-spin" />
                    ) : (
                      <RotateCcw className="h-4 w-4" />
                    )}
                    {busy === "finish"
                      ? t("admin.staging.finishBusy")
                      : t("admin.staging.finish")}
                  </Button>
                </>
              ) : null}

              {state === "disabled" || state === "stopped" || state === "error" ? (
                <Button
                  onClick={() => void run("start")}
                  disabled={state === "disabled" || busy !== null}
                >
                  {busy === "start" ? (
                    <Loader2 className="h-4 w-4 animate-spin" />
                  ) : (
                    <Power className="h-4 w-4" />
                  )}
                  {busy === "start"
                    ? t("admin.staging.startBusy")
                    : t("admin.staging.start")}
                </Button>
              ) : null}

              {transitional ? (
                <Button disabled variant="outline">
                  <Loader2 className="h-4 w-4 animate-spin" />
                  {t(`admin.staging.state.${state}`)}
                </Button>
              ) : null}

            </div>
          </>
        ) : null}

        {!loading && error ? (
          <Button
            variant="outline"
            onClick={() => void loadStatus(true)}
            disabled={busy !== null}
          >
            {t("admin.staging.retry")}
          </Button>
        ) : null}

        <p className="text-xs text-muted-foreground">
          {t(state === "disabled" ? "admin.staging.notConfigured" : "admin.staging.help")}
        </p>
      </CardContent>

      <AlertDialog open={confirmOpen} onOpenChange={setConfirmOpen}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>
              {t("admin.staging.finishTitle")}
            </AlertDialogTitle>
            <AlertDialogDescription>
              {t("admin.staging.finishDescription")}
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>{t("admin.staging.cancel")}</AlertDialogCancel>
            <AlertDialogAction
              className="bg-destructive text-white hover:bg-destructive/90"
              onClick={() => void run("finish")}
            >
              {t("admin.staging.finish")}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </Card>
  )
}
