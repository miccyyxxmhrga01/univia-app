package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class OfficerWorkspaceModelTest {
    private val uid="officer"
    private val member=CoordinatorEntry("member",mapOf("position" to "Secretary","officerTerm" to "2026-2027"))
    private fun file(id:String="file",sign:String?="pending",review:String?=null,extra:Map<String,Any?> = emptyMap()):OrganizationFile {
        val fields=mutableMapOf<String,Any?>("fileName" to "Financial Statement.pdf","documentCategory" to "Reports")
        if(sign!=null)fields["signing"]=mapOf("requestedAt" to 1000L,"dueAt" to 9000L,"description" to "Check and sign the statement.","required" to listOf(mapOf("kind" to "officer","userId" to uid,"position" to "Secretary","term" to "2026-2027","status" to sign,"signedAt" to if(sign=="signed")3000L else 0L),mapOf("kind" to "coordinator","position" to "Coordinator","status" to "pending")))
        if(review!=null)fields["reviewing"]=mapOf("requestedAt" to 2000L,"dueAt" to 10000L,"description" to "Review the totals.","required" to listOf(mapOf("userId" to uid,"position" to "Secretary","term" to "2026-2027","status" to review,"respondedAt" to if(review=="pending")0L else 4000L,"remarks" to "Saved remarks")))
        return OrganizationFile(CoordinatorEntry(id,fields+extra),"organizationDocuments")
    }
    private fun data(vararg files:OrganizationFile)=OfficerWorkspaceData(uid=uid,organization=CoordinatorEntry("org"),membership=member,files=files.toList())
    @Test fun tasksComeFromOwnAssignmentsAndActualCompletion(){
        val value=data(file(),file("review",null,"pending"),file("done","signed"),file("rejected",null,"rejected"))
        assertEquals(listOf("file"),value.tasks(1,"").map {it.file.entry.id})
        assertEquals(listOf("review"),value.tasks(2,"").map {it.file.entry.id})
        assertEquals(setOf("done","rejected"),value.tasks(3,"").map {it.file.entry.id}.toSet())
        assertEquals("For Review",value.tasks.first {it.file.entry.id=="review"}.label)
        assertTrue(value.tasks.first {it.file.entry.id=="done"}.awaiting)
        assertFalse(OfficerTask(file(),"another-officer",member).toSign)
    }
    @Test fun formerPositionsAndCancelledOrArchivedRequestsAreNotActionable(){
        val f=file()
        assertFalse(OfficerTask(f,uid,member.copy(values=member.values+("position" to "Treasurer"))).toSign)
        assertFalse(OfficerTask(f,uid,member.copy(values=member.values+("officerTerm" to "2027-2028"))).toSign)
        assertFalse(OfficerTask(file(extra=mapOf("archived" to true)),uid,member).toSign)
        val signing=f.entry.values["signing"] as Map<*,*>
        val cancelled=f.copy(entry=f.entry.copy(values=f.entry.values+("signing" to (signing+("cancelled" to true)))))
        assertFalse(OfficerTask(cancelled,uid,member).toSign)
        val r=file(sign=null,review="pending");val reviewing=r.entry.values["reviewing"] as Map<*,*>
        assertFalse(OfficerTask(r.copy(entry=r.entry.copy(values=r.entry.values+("reviewing" to (reviewing+("cancelled" to true))))),uid,member).forReview)
    }
    @Test fun reviewOnlyTasksRetainTheirDescriptionAndDueDateAfterCompletion(){
        val task=OfficerTask(file(sign=null,review="reviewed"),uid,member)
        assertEquals(10000L,task.dueAt);assertEquals("Review the totals.",task.description)
        assertEquals("Done",task.label);assertTrue(task.completed)
    }
    @Test fun historyUsesOwnRecordedEventsRatherThanOtherPeoplesAssignmentTimes(){
        val f=file(sign="signed",review="reviewed")
        val value=data(f)
        assertEquals(listOf(4000L,3000L,2000L,1000L),value.history(0,"").map {it.at})
        assertEquals("You signed a document",value.history(1,"").single().title)
        assertTrue(value.history(3,"").isEmpty())
        val otherReview=mapOf("requestedAt" to 99999L,"required" to listOf(mapOf("userId" to "other","position" to "Treasurer","status" to "pending")))
        val own=f.copy(entry=f.entry.copy(values=f.entry.values+("reviewing" to otherReview)))
        assertEquals(1000L,OfficerTask(own,uid,member).assignedAt)
        assertEquals(listOf(3000L,1000L),data(own).history(0,"").map {it.at})
    }
    @Test fun documentCategoriesAndSearchUseSavedMetadata(){
        val value=data(file(),file("renewal",sign=null,extra=mapOf("documentCategory" to "Renewal")),file("archive",extra=mapOf("archived" to true)))
        assertEquals(listOf("renewal"),value.documents(1,"").map {it.entry.id})
        assertEquals(listOf("file"),value.documents(3,"financial statement").map {it.entry.id})
        assertTrue(value.documents(2,"").isEmpty());assertTrue(value.tasks(0,"unmatched").isEmpty())
    }
    @Test fun managerSignatureIsActionableOnlyWithCurrentManagerAssignment(){
        val signing=mapOf("required" to listOf(mapOf("userId" to uid,"kind" to "manager","position" to "Organization Manager","status" to "pending")))
        val f=file(extra=mapOf("signing" to signing))
        assertFalse(OfficerTask(f,uid,member).toSign);assertTrue(OfficerTask(f,uid,member,manager=true).toSign)
    }
}
