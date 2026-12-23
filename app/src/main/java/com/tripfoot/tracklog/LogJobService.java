package com.tripfoot.tracklog;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 备通道：JobScheduler 每 3 小时兜底一次，和闹钟共用去重逻辑。 */
public class LogJobService extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        final android.content.Context app = getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Tracker.runOnce(app, "job", false);
                } catch (Throwable ignore) {
                } finally {
                    jobFinished(params, false);
                }
            }
        });
        t.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}