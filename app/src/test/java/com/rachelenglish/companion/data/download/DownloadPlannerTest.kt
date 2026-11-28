package com.rachelenglish.companion.data.download

import com.rachelenglish.companion.domain.*
import org.junit.Assert.*
import org.junit.Test

class DownloadPlannerTest {
    @Test fun automaticPreparationDoesNotDuplicatePausedFailedOrReadyLessons() {
        val lessons = (1L..4L).map { Lesson(it, it, 1, 1, "Lesson $it", LessonType.TEXT, it.toInt(), "lesson-$it", "https://example.test/$it") }
        val course = Course(1, "course", "Course", lessons = lessons)
        val tasks = listOf(
            DownloadTask("paused", 1, listOf(1), status = DownloadStatus.PAUSED),
            DownloadTask("failed", 1, listOf(2), status = DownloadStatus.FAILED),
            DownloadTask("ready", 1, listOf(3), status = DownloadStatus.READY),
        )
        assertEquals(listOf(4L), DownloadPlanner.unscheduledLessons(course, AppState(local = LocalState(downloads = tasks)), true))
    }

    @Test fun enablingVideoOnlyAddsMissingVideoCoverage() {
        val course = Course(1, "course", "Course", lessons = listOf(
            Lesson(1, 1, 1, 1, "Video", LessonType.VIDEO, 0, "video", "https://example.test/video"),
            Lesson(2, 2, 1, 1, "Text", LessonType.TEXT, 1, "text", "https://example.test/text"),
            Lesson(3, 3, 1, 1, "Online", LessonType.EXTERNAL, 2, "online", "https://example.test/online"),
            Lesson(4, 4, 1, 1, "Locked", LessonType.TEXT, 3, "locked", "https://example.test/locked", accessible = false),
        ))
        val state = AppState(local = LocalState(downloads = listOf(DownloadTask("materials", 1, listOf(1, 2)))))
        assertEquals(listOf(1L), DownloadPlanner.unscheduledLessons(course, state, true))
        assertTrue(DownloadPlanner.unscheduledLessons(course, state, false).isEmpty())
    }

    @Test fun removingEntireCourseRetainsSharedFilesForAnotherCourse() {
        val shared = AssetSpec("shared", "https://example.test/shared.mp3", AssetKind.AUDIO)
        val private = AssetSpec("private", "https://example.test/private.mp3", AssetKind.AUDIO)
        val remaining = DownloadTask("other-course", 2, listOf(20))
        val state = AppState(
            contents = mapOf(10L to LessonContent(10, assets = listOf(shared, private)), 20L to LessonContent(20, assets = listOf(shared))),
            local = LocalState(downloads = listOf(DownloadTask("removed-course", 1, listOf(10)), remaining), assets = mapOf(
                "shared" to LocalAsset("shared", shared.url, "/shared", 10, lessonIds = setOf(10, 20)),
                "private" to LocalAsset("private", private.url, "/private", 20, lessonIds = setOf(10)),
            )),
        )
        val retained = DownloadPlanner.retainedAssets(state, listOf(remaining))
        assertEquals(setOf("shared"), retained.keys)
        assertEquals(setOf(20L), retained.getValue("shared").lessonIds)
    }

    @Test fun removingVideoPlanReclaimsVideoWhileRetainingSharedTeachingImage() {
        val video = AssetSpec("video", "https://example.com/video.mp4", AssetKind.VIDEO)
        val image = AssetSpec("image", "https://example.com/teaching.png", AssetKind.IMAGE)
        val audioOnly = DownloadTask("audio-only", 1, listOf(10))
        val withVideo = DownloadTask("with-video", 1, listOf(10), includeVideo = true)
        val state = AppState(
            contents = mapOf(10L to LessonContent(10, videoUrl = video.url, downloadableVideo = true, assets = listOf(video, image))),
            local = LocalState(downloads = listOf(audioOnly, withVideo), assets = mapOf(
                video.id to LocalAsset(video.id, video.url, "/private/video", 100, lessonIds = setOf(10)),
                image.id to LocalAsset(image.id, image.url, "/private/image", 20, lessonIds = setOf(10)),
            )),
        )
        assertEquals(setOf("image"), DownloadPlanner.retainedAssets(state, listOf(audioOnly)).keys)
        assertEquals(setOf("video", "image"), DownloadPlanner.retainedAssets(state, listOf(withVideo)).keys)
    }

    @Test fun knownDependencyOfUnfinishedPlanProtectsSharedAssetBeforeReferenceRegistration() {
        val clip = AssetSpec("shared", "https://example.com/shared.mp3", AssetKind.AUDIO)
        val state = AppState(
            contents = mapOf(20L to LessonContent(20, assets = listOf(clip))),
            local = LocalState(assets = mapOf(clip.id to LocalAsset(clip.id, clip.url, "/private/shared", 10, lessonIds = setOf(10)))),
        )
        val retained = DownloadPlanner.retainedAssets(state, listOf(DownloadTask("queued", 1, listOf(20))))
        assertEquals(setOf(20L), retained.getValue(clip.id).lessonIds)
    }

    @Test fun missingLessonMetadataConservativelyPreservesPreviouslyReferencedFiles() {
        val asset = LocalAsset("unknown", "https://example.com/unknown", "/private/unknown", 10, lessonIds = setOf(10))
        val state = AppState(local = LocalState(assets = mapOf(asset.id to asset)))
        val task = DownloadTask("older", 1, listOf(10))
        assertEquals(setOf("unknown"), DownloadPlanner.retainedAssets(state, listOf(task)).keys)
        assertTrue(DownloadPlanner.retainedAssets(state, emptyList()).isEmpty())
    }

    @Test fun redownloadReferencesAreResolvedWhenAssetRegistrationIsMissing() {
        val clip = AssetSpec("clip", "https://example.com/clip.mp3", AssetKind.AUDIO)
        val tasks = listOf(DownloadTask("first", 1, listOf(10)), DownloadTask("second", 1, listOf(20)), DownloadTask("unrelated", 1, listOf(30)))
        val state = AppState(
            contents = mapOf(10L to LessonContent(10, assets = listOf(clip)), 20L to LessonContent(20, assets = listOf(clip)), 30L to LessonContent(30)),
            local = LocalState(downloads = tasks, assets = emptyMap()),
        )
        assertEquals(setOf("first", "second"), DownloadPlanner.tasksReferencing("clip", state).map { it.id }.toSet())
    }

    @Test fun videoRedownloadDoesNotRestartAudioOnlySelectionOfTheSameLesson() {
        val video = AssetSpec("video", "https://example.com/clip.mp4", AssetKind.VIDEO)
        val state = AppState(
            contents = mapOf(10L to LessonContent(10, videoUrl = video.url, downloadableVideo = true, assets = listOf(video))),
            local = LocalState(downloads = listOf(DownloadTask("audio-only", 1, listOf(10)), DownloadTask("with-video", 1, listOf(10), includeVideo = true))),
        )
        assertEquals(listOf("with-video"), DownloadPlanner.tasksReferencing("video", state).map { it.id })
    }

    @Test fun coverRedownloadFindsEverySelectionForThatCourse() {
        val cover = "https://example.com/course.png"
        val state = AppState(
            library = Library(courses = listOf(Course(1, "course", "Course", coverUrl = cover))),
            local = LocalState(downloads = listOf(DownloadTask("first", 1, listOf(10)), DownloadTask("second", 1, listOf(20)), DownloadTask("other-course", 2, listOf(30)))),
        )
        val assetId = DownloadPlanner.coverAsset(1, cover)!!.id
        assertEquals(setOf("first", "second"), DownloadPlanner.tasksReferencing(assetId, state).map { it.id }.toSet())
    }

    @Test fun includesVerifiedPrivateVideoOnlyWhenVideoWasSelected() {
        val video = "https://example.com/ordinary-playback.mp4"
        val content = LessonContent(
            lessonId = 1, videoUrl = video, downloadableVideo = true,
            assets = listOf(AssetSpec("verified-video", video, AssetKind.VIDEO)),
        )
        assertTrue(DownloadPlanner.assets(content, includeVideo = false).none { it.kind == AssetKind.VIDEO })
        val selected = DownloadPlanner.assets(content, includeVideo = true)
        assertEquals(listOf(video), selected.map { it.url })
        assertEquals("verified-video", selected.single().id)
    }

    @Test fun courseCoverIsAnOptionalLocalDependency() {
        val cover = DownloadPlanner.coverAsset(7, "https://example.com/course.png")
        assertNotNull(cover)
        assertEquals(AssetKind.IMAGE, cover!!.kind)
        assertFalse(cover.required)
        assertNull(DownloadPlanner.coverAsset(7, null))
    }

    @Test fun protectsStreamOnlySourcesWhileIncludingBothSoundboardVariants() {
        val content = LessonContent(
            lessonId = 1,
            audioUrl = "https://example.com/stream.mp3",
            videoUrl = "https://example.com/stream.mp4",
            downloadableVideo = false,
            soundboard = listOf(PhraseClip("phrase", "Example", "https://example.com/normal.mp3", "https://example.com/slow.mp3")),
            assets = listOf(AssetSpec("bad-video", "https://example.com/stream.mp4", AssetKind.VIDEO)),
        )
        val urls = DownloadPlanner.assets(content, includeVideo = true).map { it.url }
        assertEquals(setOf("https://example.com/normal.mp3", "https://example.com/slow.mp3"), urls.toSet())
    }

    @Test fun resolvesQuizAndTeachingDependenciesWithoutDuplicatingMedia() {
        val media = "https://example.com/question.mp3"
        val content = LessonContent(
            lessonId = 1,
            html = "<img src='https://example.com/teaching.png'><script src='https://example.com/remote.js'></script>",
            quiz = Quiz(listOf(QuizQuestion(1, "<audio src='$media'></audio>", listOf(QuizChoice(2, "<img src='https://example.com/answer.png'>"))))),
            assets = listOf(AssetSpec("question-audio", media, AssetKind.AUDIO)),
        )
        val assets = DownloadPlanner.assets(content, includeVideo = false)
        assertEquals(3, assets.size)
        assertEquals(1, assets.count { it.url == media })
        assertFalse(assets.any { it.url.endsWith(".js") })
    }

    @Test fun removingOnePlanPreservesSharedAssetsForRemainingLessonReferences() {
        val shared = LocalAsset("shared", "https://example.com/a.mp3", "/private/a", 10, lessonIds = setOf(1L, 2L))
        val exclusive = LocalAsset("exclusive", "https://example.com/b.mp3", "/private/b", 20, lessonIds = setOf(1L))
        val remaining = listOf(DownloadTask("other", 10, listOf(2)))
        val retained = DownloadPlanner.retainedAssets(mapOf("shared" to shared, "exclusive" to exclusive), remaining)
        assertEquals(setOf("shared"), retained.keys)
        assertEquals(setOf(2L), retained.getValue("shared").lessonIds)
    }
}
